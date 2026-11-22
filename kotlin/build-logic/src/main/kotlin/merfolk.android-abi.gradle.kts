// Feeds an Android library's release classes to Kotlin's built-in ABI validation (`kotlin {
// abiValidation { } }` in the module), so `updateKotlinAbi` and `checkKotlinAbi` cover it.
//
// The validation finds classes through Kotlin compilations, and AGP's built-in Kotlin makes none, so
// its dump task would see nothing. The task's input list (`jvm`) and element type (`JvmTargetInfo`)
// are KGP-internal, so they are reached by name: recheck this on a Kotlin Gradle plugin update. If
// KGP renames them, the build fails here rather than dumping an empty API.
val dumpTaskClass = "org.jetbrains.kotlin.gradle.tasks.abi.KotlinAbiDumpTaskImpl"

tasks.matching { it.javaClass.name.removeSuffix("_Decorated") == dumpTaskClass }.configureEach {
    val task = this
    val classes = project.files(
        project.tasks.named("compileReleaseKotlin").flatMap { it.property("destinationDirectory") as DirectoryProperty },
    )
    val infoClass = Class.forName("$dumpTaskClass\$JvmTargetInfo", true, task.javaClass.classLoader)
    val info = infoClass.getConstructor(String::class.java, FileCollection::class.java).newInstance("", classes)
    @Suppress("UNCHECKED_CAST")
    (task.property("jvm") as ListProperty<Any>).add(info)
}

// AGP does not hang the check on `check`; the JVM core gets that from Kotlin.
tasks.named("check") { dependsOn("checkKotlinAbi") }
