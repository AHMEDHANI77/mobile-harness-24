package com.jarves.mh.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class AndroidStackImportTest {
    @Test fun acceptsTheKnownAndroidStackPaths() {
        assertEquals(
            "root/android-sdk/platforms/android-36/android.jar",
            validatedAndroidStackEntryPath("root/android-sdk/platforms/android-36/android.jar", false),
        )
        assertEquals(
            "root/maven/localMvnRepository",
            validatedAndroidStackEntryPath("./root/maven/localMvnRepository/", true),
        )
        assertEquals(
            "root/.pocket-android-tools-version",
            validatedAndroidStackEntryPath("root/.pocket-android-tools-version", false),
        )
        assertEquals(
            "opt/gradle/gradle-8.14.3/bin/gradle",
            validatedAndroidStackEntryPath("opt/gradle/gradle-8.14.3/bin/gradle", false),
        )
        assertEquals(
            "opt/jdk-17.0.20.1+1/bin/java",
            validatedAndroidStackEntryPath("opt/jdk-17.0.20.1+1/bin/java", false),
        )
        assertEquals("usr/local/bin/java", validatedAndroidStackEntryPath("usr/local/bin/java", false))
        assertEquals(
            ".pocket-dev-stacks.json",
            validatedAndroidStackEntryPath(".pocket-dev-stacks.json", false),
        )
        // Parent directories tar may list on the way down.
        assertEquals("root", validatedAndroidStackEntryPath("root/", true))
        assertEquals("usr/local/bin", validatedAndroidStackEntryPath("usr/local/bin/", true))
        assertEquals("opt/gradle", validatedAndroidStackEntryPath("opt/gradle/", true))
        // The archive root itself is skipped, not rejected.
        assertNull(validatedAndroidStackEntryPath("./", true))
        assertNull(validatedAndroidStackEntryPath(".", true))
    }

    @Test fun rejectsAbsoluteTraversalAndUnknownPaths() {
        val rejected = listOf(
            "/root/android-sdk/platforms/android-36/android.jar",
            "../root/android-sdk/evil",
            "root/android-sdk/../../etc/passwd",
            "root/android-sdk/./evil",
            "root//android-sdk/evil",
            "etc/passwd",
            "root/.ssh/authorized_keys",
            "root/projects/test2/android-stack-backup.tar.gz",
            "opt/other-tool/bin/run",
            "usr/local/bin/node",
            "usr/local/bin/java/evil",
            ".pocket-runtime-ready",
            "root\\android-sdk\\evil",
            "",
        )
        rejected.forEach { name ->
            assertThrows("expected rejection of $name", IllegalArgumentException::class.java) {
                validatedAndroidStackEntryPath(name, false)
            }
        }
    }

    @Test fun rejectsWrongEntryKindsForKnownPaths() {
        // A symlink/file where a toolchain directory belongs, and vice versa.
        assertThrows(IllegalArgumentException::class.java) {
            validatedAndroidStackEntryPath("opt/gradle", false)
        }
        assertThrows(IllegalArgumentException::class.java) {
            validatedAndroidStackEntryPath("root", false)
        }
        assertThrows(IllegalArgumentException::class.java) {
            validatedAndroidStackEntryPath("usr/local/bin/java", true)
        }
        assertThrows(IllegalArgumentException::class.java) {
            validatedAndroidStackEntryPath(".pocket-dev-stacks.json", true)
        }
    }

    @Test fun acceptsInternalSymlinks() {
        // Guest-absolute link, as the JDK links in /usr/local/bin are stored.
        assertEquals(
            "opt/jdk-17.0.20.1+1/bin/java",
            validatedAndroidStackSymlinkTarget("usr/local/bin/java", "/opt/jdk-17.0.20.1+1/bin/java"),
        )
        // Relative link that stays inside the rootfs.
        assertEquals(
            "opt/jdk-17.0.20.1+1/bin/java",
            validatedAndroidStackSymlinkTarget(
                "usr/local/bin/java",
                "../../../opt/jdk-17.0.20.1+1/bin/java",
            ),
        )
        assertEquals(
            "root/android-sdk/build-tools/35.0.0/lib64/libc++.so",
            validatedAndroidStackSymlinkTarget(
                "root/android-sdk/build-tools/35.0.0/lib/libc++.so",
                "../lib64/libc++.so",
            ),
        )
    }

    @Test fun rejectsSymlinksEscapingTheRootfs() {
        val escaping = listOf(
            "usr/local/bin/java" to "../../../../etc/passwd",
            "usr/local/bin/java" to "../../../..",
            "root/android-sdk/evil" to "../../../data/data/com.jarves.mh.ubuntu24/files",
            "opt/gradle/evil" to "/../etc/passwd",
            "opt/gradle/evil" to "",
            "opt/gradle/evil" to "/",
        )
        escaping.forEach { (entry, target) ->
            assertThrows("expected rejection of $entry -> $target", IllegalArgumentException::class.java) {
                validatedAndroidStackSymlinkTarget(entry, target)
            }
        }
    }

    @Test fun hardLinksMustTargetAllowedStackFiles() {
        assertEquals(
            "opt/jdk-17.0.20.1+1/bin/java",
            validatedAndroidStackHardLinkTarget("opt/jdk-17.0.20.1+1/bin/java"),
        )
        assertThrows(IllegalArgumentException::class.java) {
            validatedAndroidStackHardLinkTarget("/etc/passwd")
        }
        assertThrows(IllegalArgumentException::class.java) {
            validatedAndroidStackHardLinkTarget("root/.ssh/id_rsa")
        }
        assertThrows(IllegalArgumentException::class.java) {
            validatedAndroidStackHardLinkTarget("../outside")
        }
    }
}
