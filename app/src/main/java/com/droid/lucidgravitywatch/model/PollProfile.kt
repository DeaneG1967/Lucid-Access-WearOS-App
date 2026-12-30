package com.droid.lucidgravitywatch.model

enum class PollProfile(val idleMs: Long) {
    BALANCED(3_000L), SAVER(10_000L), RESPONSIVE(2_000L);

    fun next() = entries[(ordinal + 1) % entries.size]
}
