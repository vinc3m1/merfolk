package com.makeramen.merfolk.core

/**
 * Marks API in the preview tier: public, but it may change in a minor release.
 * See the native architecture doc, section 3 ("Tiers").
 */
@RequiresOptIn(
    message = "Preview merfolk API: it may change in a minor release.",
    level = RequiresOptIn.Level.ERROR,
)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY, AnnotationTarget.TYPEALIAS)
public annotation class MerfolkPreview
