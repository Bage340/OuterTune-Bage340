package com.dd3boh.outertune.utils

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class DuplicateReviewControllerTest {
    private val rows = listOf("one", "two").map {
        DuplicateReviewTrack(it, "Recording", listOf(DuplicateReviewArtist("artist", "Artist")), 100, false, null)
    }

    @Test fun completedReviewKeepsMetadataOnlyForDisplayedCandidates() = runBlocking<Unit> {
        val parent = SupervisorJob()
        try {
            val snapshot = rows + rows.first().copy(id = "unmatched", title = "Other")
            val controller = DuplicateReviewController(CoroutineScope(parent + Dispatchers.Default), { snapshot })
            assertTrue(controller.start())
            val accepted = await(controller, DuplicateReviewPhase.COMPLETED).accepted!!
            assertEquals(3, accepted.result.reviewedTrackCount)
            assertEquals(setOf("one", "two"), accepted.tracksById.keys)
        } finally { parent.cancelAndJoin() }
    }

    @Test fun secondGestureIsRejectedUntilTheCurrentJobCompletes() = runBlocking<Unit> {
        val parent = SupervisorJob()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val loads = AtomicInteger()
        try {
            val controller = DuplicateReviewController(CoroutineScope(parent + Dispatchers.Default), {
                loads.incrementAndGet()
                entered.complete(Unit)
                release.await()
                rows
            })
            assertTrue(controller.start())
            entered.await()
            assertFalse(controller.start())
            release.complete(Unit)
            await(controller, DuplicateReviewPhase.COMPLETED)
            assertEquals(1, loads.get())
        } finally { parent.cancelAndJoin() }
    }

    @Test fun loaderFailureRetainsThePreviousAcceptedResultAndCause() = runBlocking<Unit> {
        val parent = SupervisorJob()
        val failing = AtomicBoolean()
        val failure = IllegalStateException("Owned snapshot failure")
        try {
            val controller = DuplicateReviewController(CoroutineScope(parent + Dispatchers.Default), {
                if (failing.get()) throw failure else rows
            })
            controller.start()
            val accepted = await(controller, DuplicateReviewPhase.COMPLETED).accepted
            parent.children.toList().forEach { it.join() }
            failing.set(true)
            assertTrue(controller.start())
            val failed = await(controller, DuplicateReviewPhase.FAILED)
            assertSame(accepted, failed.accepted)
            assertEquals(failure.javaClass, failed.failure?.javaClass)
            assertEquals(failure.message, failed.failure?.message)
        } finally { parent.cancelAndJoin() }
    }

    @Test fun detectorFailureDoesNotReplaceAcceptedResults() = runBlocking<Unit> {
        val parent = SupervisorJob()
        val failing = AtomicBoolean()
        val failure = IllegalArgumentException("Owned review failure")
        try {
            val controller = DuplicateReviewController(CoroutineScope(parent + Dispatchers.Default), { rows }, { snapshot ->
                if (failing.get()) throw failure else reviewDuplicateTrackCandidates(snapshot)
            })
            controller.start()
            val accepted = await(controller, DuplicateReviewPhase.COMPLETED).accepted
            parent.children.toList().forEach { it.join() }
            failing.set(true)
            controller.start()
            val failed = await(controller, DuplicateReviewPhase.FAILED)
            assertSame(accepted, failed.accepted)
            assertEquals(failure.javaClass, failed.failure?.javaClass)
            assertEquals(failure.message, failed.failure?.message)
        } finally { parent.cancelAndJoin() }
    }

    @Test fun cancellationDuringSnapshotKeepsAcceptedResultAndAllowsExplicitRetry() = runBlocking<Unit> {
        val parent = SupervisorJob()
        val waiting = AtomicBoolean()
        val entered = CompletableDeferred<Unit>()
        try {
            val controller = DuplicateReviewController(CoroutineScope(parent + Dispatchers.Default), {
                if (waiting.get()) { entered.complete(Unit); awaitCancellation() }
                rows
            })
            controller.start()
            val accepted = await(controller, DuplicateReviewPhase.COMPLETED).accepted
            parent.children.toList().forEach { it.join() }
            waiting.set(true)
            controller.start()
            entered.await()
            controller.cancel()
            assertSame(accepted, await(controller, DuplicateReviewPhase.CANCELLED).accepted)
            parent.children.toList().forEach { it.join() }
            waiting.set(false)
            assertTrue(controller.start())
            await(controller, DuplicateReviewPhase.COMPLETED)
        } finally { parent.cancelAndJoin() }
    }

    @Test fun cancellationDuringDetectorCannotPublishACompletedResult() = runBlocking<Unit> {
        val parent = SupervisorJob()
        val entered = CompletableDeferred<Unit>()
        try {
            val controller = DuplicateReviewController(CoroutineScope(parent + Dispatchers.Default), { rows }, {
                entered.complete(Unit)
                awaitCancellation()
            })
            controller.start()
            entered.await()
            assertEquals(DuplicateReviewPhase.REVIEWING, controller.progress.value.phase)
            controller.cancel()
            assertEquals(null, await(controller, DuplicateReviewPhase.CANCELLED).accepted)
        } finally { parent.cancelAndJoin() }
    }

    @Test fun disposingTheOwnerCancelsItsJobWithoutAutomaticRestart() = runBlocking<Unit> {
        val parent = SupervisorJob()
        val entered = CompletableDeferred<Unit>()
        val controller = DuplicateReviewController(CoroutineScope(parent + Dispatchers.Default), {
            entered.complete(Unit)
            awaitCancellation()
        })
        controller.start()
        entered.await()
        parent.cancelAndJoin()
        assertEquals(DuplicateReviewPhase.CANCELLED, controller.progress.value.phase)
        assertFalse(controller.start())
    }

    @Test fun alreadyCancelledOwnerCannotStartAStuckLoadingState() = runBlocking<Unit> {
        val parent = SupervisorJob()
        parent.cancelAndJoin()
        val controller = DuplicateReviewController(CoroutineScope(parent + Dispatchers.Default), { error("Must not load") })
        assertFalse(controller.start())
        assertEquals(DuplicateReviewPhase.IDLE, controller.progress.value.phase)
    }

    @Test fun cancelBetweenLastCoroutineCheckAndPublicationRetainsPreviouslyAcceptedResult() = runBlocking<Unit> {
        val parent = SupervisorJob()
        val atPublication = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val blockPublication = AtomicBoolean()
        try {
            val controller = DuplicateReviewController(CoroutineScope(parent + Dispatchers.Default), {
                if (blockPublication.get()) rows.map { it.copy(id = "other-" + it.id) } else rows
            }, beforeSuccessPublication = {
                if (blockPublication.get()) {
                    atPublication.complete(Unit)
                    check(release.await(5, TimeUnit.SECONDS))
                }
            })
            assertTrue(controller.start())
            val previouslyAccepted = await(controller, DuplicateReviewPhase.COMPLETED).accepted
            parent.children.toList().forEach { it.join() }
            blockPublication.set(true)
            assertTrue(controller.start())
            withTimeout(5_000) { atPublication.await() }
            controller.cancel()
            release.countDown()
            val cancelled = await(controller, DuplicateReviewPhase.CANCELLED)
            assertSame(previouslyAccepted, cancelled.accepted)
            assertEquals(setOf("one", "two"), cancelled.accepted?.tracksById?.keys)
            parent.children.toList().forEach { it.join() }
            assertTrue(controller.start())
            assertEquals(setOf("other-one", "other-two"), await(controller, DuplicateReviewPhase.COMPLETED).accepted?.tracksById?.keys)
        } finally {
            release.countDown()
            parent.cancelAndJoin()
        }
    }

    @Test fun completedPublicationIsNotRelabelledByLaterCancel() = runBlocking<Unit> {
        val parent = SupervisorJob()
        try {
            val controller = DuplicateReviewController(CoroutineScope(parent + Dispatchers.Default), { rows })
            assertTrue(controller.start())
            val state = await(controller, DuplicateReviewPhase.COMPLETED)
            controller.cancel()
            parent.children.toList().forEach { it.join() }
            assertSame(state, controller.progress.value)
        } finally { parent.cancelAndJoin() }
    }

    @Test fun resultDialogStateIsInMemoryAndOpeningRequiresAnAcceptedReview() = runBlocking<Unit> {
        val parent = SupervisorJob()
        try {
            val controller = DuplicateReviewController(CoroutineScope(parent + Dispatchers.Default), { rows })
            controller.openResults()
            assertFalse(controller.progress.value.resultsOpen)
            assertTrue(controller.start())
            val presentation = await(controller, DuplicateReviewPhase.COMPLETED).accepted!!
            val group = presentation.result.groups.single().id
            assertFalse(controller.progress.value.resultsOpen)
            controller.openResults()
            controller.toggleGroup(presentation, group)
            assertTrue(controller.progress.value.resultsOpen)
            assertEquals(group, controller.progress.value.expandedGroupId)
            controller.dismissResults()
            assertFalse(controller.progress.value.resultsOpen)
            assertEquals(null, controller.progress.value.expandedGroupId)
            assertSame(presentation, controller.progress.value.accepted)
            controller.openResults()
            assertEquals(null, controller.progress.value.expandedGroupId)
        } finally { parent.cancelAndJoin() }
    }

    @Test fun cancellingRefreshKeepsTheSameOpenAcceptedPresentationAndGroup() = runBlocking<Unit> {
        val parent = SupervisorJob()
        val pauseNext = AtomicBoolean()
        val entered = CompletableDeferred<Unit>()
        try {
            val controller = DuplicateReviewController(CoroutineScope(parent + Dispatchers.Default), {
                if (pauseNext.get()) {
                    entered.complete(Unit)
                    awaitCancellation()
                }
                rows
            })
            assertTrue(controller.start())
            val presentation = await(controller, DuplicateReviewPhase.COMPLETED).accepted!!
            parent.children.toList().forEach { it.join() }
            val group = presentation.result.groups.single().id
            controller.openResults()
            controller.toggleGroup(presentation, group)
            pauseNext.set(true)
            assertTrue(controller.start())
            withTimeout(5_000) { entered.await() }
            assertSame(presentation, controller.progress.value.accepted)
            controller.cancel()
            val cancelled = await(controller, DuplicateReviewPhase.CANCELLED)
            assertSame(presentation, cancelled.accepted)
            assertTrue(cancelled.resultsOpen)
            assertEquals(group, cancelled.expandedGroupId)
        } finally { parent.cancelAndJoin() }
    }

    @Test fun newAcceptedSnapshotRejectsDetachedGroupActionsAndDropsInvalidExpansion() = runBlocking<Unit> {
        val parent = SupervisorJob()
        val change = AtomicBoolean()
        try {
            val controller = DuplicateReviewController(CoroutineScope(parent + Dispatchers.Default), {
                if (change.get()) rows.map { it.copy(id = "fresh-" + it.id) } else rows
            })
            assertTrue(controller.start())
            val first = await(controller, DuplicateReviewPhase.COMPLETED).accepted!!
            parent.children.toList().forEach { it.join() }
            controller.openResults()
            controller.toggleGroup(first, first.result.groups.single().id)
            change.set(true)
            assertTrue(controller.start())
            val next = await(controller, DuplicateReviewPhase.COMPLETED)
            val second = next.accepted!!
            assertTrue(next.resultsOpen)
            assertEquals(null, next.expandedGroupId)
            val newGroup = second.result.groups.single().id
            controller.toggleGroup(first, newGroup)
            assertEquals(null, controller.progress.value.expandedGroupId)
            controller.toggleGroup(second, newGroup)
            assertEquals(newGroup, controller.progress.value.expandedGroupId)
        } finally { parent.cancelAndJoin() }
    }

    @Test fun destinationRemovalDiscardsPresentationAndCancelsReadsEvenWithTheScopeAlive() = runBlocking<Unit> {
        val parent = SupervisorJob()
        val paused = AtomicBoolean()
        val entered = CompletableDeferred<Unit>()
        val left = CompletableDeferred<Unit>()
        val loads = AtomicInteger()
        try {
            val controller = DuplicateReviewController(CoroutineScope(parent + Dispatchers.Default), {
                loads.incrementAndGet()
                if (paused.get()) {
                    entered.complete(Unit)
                    try { awaitCancellation() } finally { left.complete(Unit) }
                }
                rows
            })
            assertTrue(controller.start())
            await(controller, DuplicateReviewPhase.COMPLETED)
            parent.children.toList().forEach { it.join() }
            controller.openResults()
            paused.set(true)
            assertTrue(controller.start())
            withTimeout(5_000) { entered.await() }
            controller.close()
            withTimeout(5_000) { left.await() }
            parent.children.toList().forEach { it.join() }
            assertTrue(parent.isActive)
            assertEquals(DuplicateReviewProgress(), controller.progress.value)
            assertFalse(controller.start())
            controller.openResults()
            assertFalse(controller.progress.value.resultsOpen)
            assertEquals(2, loads.get())
            val fresh = DuplicateReviewController(CoroutineScope(parent + Dispatchers.Default), {
                loads.incrementAndGet()
                rows
            })
            assertEquals(DuplicateReviewProgress(), fresh.progress.value)
            assertEquals(2, loads.get())
        } finally { parent.cancelAndJoin() }
    }

    @Test fun removingDestinationAtPublicationNeverRepopulatesIt() = runBlocking<Unit> {
        val parent = SupervisorJob()
        val atPublication = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        try {
            val controller = DuplicateReviewController(CoroutineScope(parent + Dispatchers.Default), { rows },
                beforeSuccessPublication = {
                    atPublication.complete(Unit)
                    check(release.await(5, TimeUnit.SECONDS))
                })
            assertTrue(controller.start())
            withTimeout(5_000) { atPublication.await() }
            controller.close()
            release.countDown()
            parent.children.toList().forEach { it.join() }
            assertEquals(DuplicateReviewProgress(), controller.progress.value)
            assertFalse(controller.start())
        } finally {
            release.countDown()
            parent.cancelAndJoin()
        }
    }

    private suspend fun await(controller: DuplicateReviewController, phase: DuplicateReviewPhase): DuplicateReviewProgress =
        withTimeout(5000) { controller.progress.first { it.phase == phase } }
}
