package io.github.tycho991.openframe.core

import java.util.Collections
import java.util.IdentityHashMap

/** [this] and its causes, innermost last; the chain ends at a cause it has already returned, so a cycle ends too. */
fun Throwable.causes(): Sequence<Throwable> {
    val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
    return generateSequence(this) { it.cause }.takeWhile { seen.add(it) }
}
