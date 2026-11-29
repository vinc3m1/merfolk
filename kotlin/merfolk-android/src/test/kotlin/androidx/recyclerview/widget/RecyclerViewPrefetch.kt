package androidx.recyclerview.widget

/**
 * Prefetches the row at [position] as GapWorker does between frames (its `prefetchPositionWithDeadline`):
 * bound, never attached, and kept in the recycler's view cache. GapWorker's own timing (the frame
 * deadline from the display's vsync) is not Robolectric's, so the test calls this instead. In this
 * package for the recycler's package-private members; test sources only.
 */
internal fun RecyclerView.prefetchForTest(position: Int): RecyclerView.ViewHolder? {
    val recycler = mRecycler
    onEnterLayoutOrScroll()
    try {
        val holder = recycler.tryGetViewHolderForPositionByDeadline(position, false, RecyclerView.FOREVER_NS) ?: return null
        if (holder.isBound && !holder.isInvalid) {
            recycler.recycleView(holder.itemView)
        } else {
            recycler.addViewHolderToRecycledViewPool(holder, false)
        }
        return holder
    } finally {
        onExitLayoutOrScroll(false)
    }
}
