package com.dd3boh.outertune.ui.component

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import sh.calvin.reorderable.DragGestureDetector

/** Reorderable's stop callback does not distinguish an up from a cancellation. */
@Composable
internal fun rememberExplicitDropDetector(
    onStart: () -> Any?,
    onFinish: (Any, Boolean) -> Unit,
): DragGestureDetector {
    val start = rememberUpdatedState(onStart)
    val finish = rememberUpdatedState(onFinish)
    return remember {
        object : DragGestureDetector {
            override suspend fun PointerInputScope.detect(
                onDragStart: (Offset) -> Unit,
                onDragEnd: () -> Unit,
                onDragCancel: () -> Unit,
                onDrag: (PointerInputChange, Offset) -> Unit,
            ) {
                var ticket: Any? = null
                fun finishWith(released: Boolean, notifyDetector: () -> Unit) {
                    val ending = ticket ?: return
                    ticket = null
                    var stopped = false
                    try {
                        notifyDetector()
                        stopped = true
                    } finally {
                        finish.value(ending, released && stopped)
                    }
                }
                try {
                    detectDragGestures(
                        onDragStart = { position ->
                            ticket = start.value()
                            if (ticket != null) onDragStart(position)
                        },
                        onDragEnd = { finishWith(true, onDragEnd) },
                        onDragCancel = { finishWith(false, onDragCancel) },
                        onDrag = { change, amount -> if (ticket != null) onDrag(change, amount) },
                    )
                } finally {
                    // Disposal/interruption is never an implicit drop.
                    finishWith(false, onDragCancel)
                }
            }
        }
    }
}
