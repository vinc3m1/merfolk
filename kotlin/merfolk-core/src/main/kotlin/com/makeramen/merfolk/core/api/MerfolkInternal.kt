package com.makeramen.merfolk.core

/**
 * Marks API in the internal tier: public only so merfolk's own Android modules can use it. Apps that
 * use it get a compile error. See the native architecture doc, section 3 ("Tiers"). The Swift side
 * uses `package` access instead.
 */
@RequiresOptIn(
    message = "Internal merfolk API: for merfolk's own modules only; it changes without notice.",
    level = RequiresOptIn.Level.ERROR,
)
@Retention(AnnotationRetention.BINARY)
@Target(
    AnnotationTarget.CLASS, AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY, AnnotationTarget.TYPEALIAS,
    AnnotationTarget.CONSTRUCTOR,
)
public annotation class MerfolkInternal
