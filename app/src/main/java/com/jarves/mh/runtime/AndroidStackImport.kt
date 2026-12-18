package com.jarves.mh.runtime

/**
 * Path validation for importing a user-picked `android-stack-backup.tar.gz`.
 *
 * The backup is created inside the guest with `tar -czf ... -C /` over exactly
 * the Android toolchain paths below, so the importer accepts nothing else.
 * These helpers are pure (no Android APIs) so they can be unit-tested.
 */

/** Directory trees that make up the Android stack, guest-root relative. */
internal val ANDROID_STACK_DIR_PREFIXES = listOf(
    "root/android-sdk",
    "root/maven",
    "opt/gradle",
    "opt/jdk-17.0.20.1+1",
)

/** Single files that make up the Android stack, guest-root relative. */
internal val ANDROID_STACK_EXACT_FILES = listOf(
    "root/.pocket-android-tools-version",
    ".pocket-dev-stacks.json",
    "usr/local/bin/java",
    "usr/local/bin/javac",
    "usr/local/bin/jar",
    "usr/local/bin/jarsigner",
    "usr/local/bin/javadoc",
    "usr/local/bin/keytool",
)

/** Parent directories tar may list on the way to the paths above. */
private val ANDROID_STACK_PARENT_DIRS = setOf(
    "root",
    "opt",
    "usr",
    "usr/local",
    "usr/local/bin",
)

/**
 * Validates one tar entry name and returns its normalized guest-root-relative
 * path, or null for the archive root itself (`.` / `./`), which is skipped.
 * Throws [IllegalArgumentException] for absolute paths, `..` traversal, and
 * anything outside the known Android stack paths.
 */
internal fun validatedAndroidStackEntryPath(rawName: String, isDirectory: Boolean): String? {
    require(rawName.isNotEmpty() && '\u0000' !in rawName && '\\' !in rawName) {
        "unsafe archive entry name"
    }
    var name = rawName
    while (name.startsWith("./")) name = name.removePrefix("./")
    if (name.isEmpty() || name == ".") return null
    require(!name.startsWith('/')) { "absolute archive path" }
    val segments = name.split('/')
    val trimmed = if (segments.last().isEmpty()) segments.dropLast(1) else segments
    require(trimmed.isNotEmpty() && trimmed.none { it.isEmpty() || it == "." || it == ".." }) {
        "archive path traversal"
    }
    val path = trimmed.joinToString("/")
    val isDirOnly = path in ANDROID_STACK_PARENT_DIRS || path in ANDROID_STACK_DIR_PREFIXES
    when {
        path in ANDROID_STACK_EXACT_FILES ->
            require(!isDirectory) { "expected a file, not a directory" }
        isDirOnly ->
            require(isDirectory) { "expected a directory" }
        ANDROID_STACK_DIR_PREFIXES.any { path.startsWith("$it/") } -> Unit
        else -> throw IllegalArgumentException("path is not part of the Android stack")
    }
    return path
}

/**
 * Validates a symlink target for an entry at [entryPath] and returns the
 * guest-root-relative path it resolves to. Absolute targets are guest paths
 * (PRoot maps `/` onto the rootfs), so `/opt/jdk-.../bin/java` is internal;
 * relative targets must not climb above the rootfs root, where the host
 * filesystem would resolve them outside the app.
 */
internal fun validatedAndroidStackSymlinkTarget(entryPath: String, linkName: String): String {
    require(linkName.isNotEmpty() && '\u0000' !in linkName && '\\' !in linkName) {
        "unsafe symlink target"
    }
    val resolved = ArrayDeque<String>()
    if (!linkName.startsWith('/')) {
        resolved.addAll(entryPath.split('/').dropLast(1))
    }
    for (segment in linkName.split('/')) {
        when (segment) {
            "", "." -> Unit
            ".." -> {
                require(resolved.isNotEmpty()) { "symlink points outside the runtime" }
                resolved.removeLast()
            }
            else -> resolved.addLast(segment)
        }
    }
    require(resolved.isNotEmpty()) { "symlink points outside the runtime" }
    return resolved.joinToString("/")
}

/**
 * Validates a hard-link target, which tar stores as another archive member
 * name. It must itself be an allowed Android stack file path.
 */
internal fun validatedAndroidStackHardLinkTarget(linkName: String): String =
    validatedAndroidStackEntryPath(linkName, isDirectory = false)
        ?: throw IllegalArgumentException("hard link points outside the Android stack")
