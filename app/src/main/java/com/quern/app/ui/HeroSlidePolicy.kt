package com.quern.app.ui

/** Which featured slide a LEFT/RIGHT press on the Home hero should show. */
object HeroSlidePolicy {
    /**
     * [currentIndex] is negative when the hero shows a title that is not one of the slides.
     * Returns null when the key should do its normal focus move instead: forward wraps like
     * auto-advance, back stops at the first slide so the sidebar stays reachable.
     */
    fun targetIndex(currentIndex: Int, forward: Boolean, slideCount: Int): Int? {
        if (slideCount <= 0) return null
        val target = when {
            forward -> if (currentIndex < 0) 0 else (currentIndex + 1) % slideCount
            currentIndex <= 0 -> return null
            else -> currentIndex - 1
        }
        return target.takeIf { it != currentIndex }
    }
}
