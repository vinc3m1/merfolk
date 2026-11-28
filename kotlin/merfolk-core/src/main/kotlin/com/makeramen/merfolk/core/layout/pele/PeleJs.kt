package com.makeramen.merfolk.core.layout.pele

import com.makeramen.merfolk.core.IntCompare
import com.makeramen.merfolk.core.StableSort

// The JavaScript array behaviour that the Pele port relies on, so that it computes what Pele computes
// in V8, to the bit. Internal. Port changes line by line to the Swift twin (next step). JavaScript's
// numbers (round, hypot, sign, `||`) and its stable sort are Js and StableSort, shared with the
// families (Js.kt).

/** [StableSort.sort] of all of [list]. */
internal fun StableSort.sort(list: IntList, cmp: IntCompare) {
    sort(list.items, 0, list.size, cmp)
}

/** A growable list of ints: JavaScript's `number[]` where it holds indices. */
internal class IntList(capacity: Int = 8) {
    var items: IntArray = IntArray(if (capacity < 1) 1 else capacity)
        private set
    var size: Int = 0
        private set

    operator fun get(i: Int): Int {
        if (i >= size) throw IndexOutOfBoundsException("index $i, size $size")
        return items[i]
    }

    operator fun set(i: Int, v: Int) {
        if (i >= size) throw IndexOutOfBoundsException("index $i, size $size")
        items[i] = v
    }

    fun add(v: Int) {
        if (size == items.size) items = items.copyOf(items.size * 2)
        items[size] = v
        size++
    }

    fun removeLast(): Int {
        size--
        return items[size]
    }

    fun last(): Int = get(size - 1)

    fun clear() {
        size = 0
    }

    fun isEmpty(): Boolean = size == 0

    fun toArray(): IntArray = items.copyOf(size)
}

/** A growable list of doubles: JavaScript's `number[]` where it holds coordinates. */
internal class DoubleList(capacity: Int = 8) {
    var items: DoubleArray = DoubleArray(if (capacity < 1) 1 else capacity)
        private set
    var size: Int = 0
        private set

    operator fun get(i: Int): Double {
        if (i >= size) throw IndexOutOfBoundsException("index $i, size $size")
        return items[i]
    }

    operator fun set(i: Int, v: Double) {
        if (i >= size) throw IndexOutOfBoundsException("index $i, size $size")
        items[i] = v
    }

    fun add(v: Double) {
        if (size == items.size) items = items.copyOf(items.size * 2)
        items[size] = v
        size++
    }

    /** `list[i] = v` in JavaScript, where i may be the length: then the list grows by one. */
    fun put(i: Int, v: Double) {
        if (i == size) add(v) else set(i, v)
    }

    fun removeLast(): Double {
        size--
        return items[size]
    }

    fun clear() {
        size = 0
    }

    fun toArray(): DoubleArray = items.copyOf(size)
}
