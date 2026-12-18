package com.jarves.mh.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GitCommitAndPushScriptTest {
    @get:Rule val temp = TemporaryFolder()

    private fun run(dir: File, vararg command: String, env: Map<String, String> = emptyMap()): Pair<Int, String> {
        val process = ProcessBuilder(*command).directory(dir).redirectErrorStream(true)
            .apply { environment().putAll(env) }.start()
        val output = process.inputStream.bufferedReader().readText()
        return process.waitFor() to output
    }

    @Test
    fun `script commits with a quoted message and pushes to origin`() {
        assumeTrue(File("/usr/bin/git").canExecute() && File("/bin/bash").canExecute())
        val remote = temp.newFolder("remote.git")
        run(remote, "git", "init", "--bare", "-q")
        val work = temp.newFolder("work")
        run(work, "git", "init", "-q")
        run(work, "git", "remote", "add", "origin", remote.absolutePath)
        File(work, "hello.txt").writeText("hi")
        val script = File(temp.root, "push.sh").apply {
            writeText(gitCommitAndPushScript("Fix: it's \"quoted\" \$(rm -rf /)", "/nonexistent/gh"))
        }
        val isolated = mapOf("HOME" to temp.root.absolutePath, "GIT_CONFIG_NOSYSTEM" to "1")
        val (exit, output) = run(work, "/bin/bash", script.absolutePath, env = isolated)
        assertEquals(output, 0, exit)
        val (_, log) = run(remote, "git", "log", "--all", "--format=%s")
        assertEquals("Fix: it's \"quoted\" \$(rm -rf /)", log.trim())

        val (secondExit, secondOutput) = run(work, "/bin/bash", script.absolutePath, env = isolated)
        assertEquals(secondOutput, 0, secondExit)
        assertTrue(secondOutput.contains("لا توجد تغييرات"))
    }

    private fun env() = mapOf("HOME" to temp.root.absolutePath, "GIT_CONFIG_NOSYSTEM" to "1")

    private fun seededRemote(): Pair<File, File> {
        val remote = temp.newFolder("remote-${System.nanoTime()}.git")
        run(remote, "git", "init", "--bare", "-q", "-b", "main")
        val work = temp.newFolder("work-${System.nanoTime()}")
        run(work, "git", "init", "-q", "-b", "main", env = env())
        run(work, "git", "config", "user.email", "a@test", env = env())
        run(work, "git", "config", "user.name", "A", env = env())
        run(work, "git", "remote", "add", "origin", remote.absolutePath, env = env())
        File(work, "hello.txt").writeText("base\n")
        run(work, "git", "add", "-A", env = env())
        run(work, "git", "commit", "-qm", "base", env = env())
        run(work, "git", "push", "-q", "-u", "origin", "main", env = env())
        return remote to work
    }

    private fun otherClone(remote: File): File {
        val other = temp.newFolder("other-${System.nanoTime()}")
        run(temp.root, "git", "clone", "-q", remote.absolutePath, other.absolutePath, env = env())
        run(other, "git", "config", "user.email", "b@test", env = env())
        run(other, "git", "config", "user.name", "B", env = env())
        return other
    }

    @Test
    fun `sync fast-forwards when behind and commits selected files only`() {
        assumeTrue(File("/usr/bin/git").canExecute() && File("/bin/bash").canExecute())
        val (remote, work) = seededRemote()
        val other = otherClone(remote)
        File(other, "remote.txt").writeText("remote\n")
        run(other, "git", "add", "-A", env = env()); run(other, "git", "commit", "-qm", "remote", env = env())
        run(other, "git", "push", "-q", env = env())
        File(work, "selected.txt").writeText("selected\n")
        File(work, "unselected.txt").writeText("keep local\n")
        val script = File(temp.root, "sync.sh").apply {
            writeText(gitCommitAndPushScript("selected", "/nonexistent/gh", listOf("selected.txt")))
        }
        // Selective + behind must stop safely without losing unselected work.
        val (blockedExit, blocked) = run(work, "/bin/bash", script.absolutePath, env = env())
        assertEquals(blocked, 2, blockedExit)
        assertTrue(File(work, "unselected.txt").isFile)
        // Selecting everything syncs and pushes.
        val all = File(temp.root, "sync-all.sh").apply {
            writeText(gitCommitAndPushScript("all", "/nonexistent/gh"))
        }
        val (exit, output) = run(work, "/bin/bash", all.absolutePath, env = env())
        assertEquals(output, 0, exit)
        assertTrue(File(work, "remote.txt").isFile)
        val (_, tree) = run(remote, "git", "ls-tree", "-r", "--name-only", "main")
        assertTrue("selected.txt" in tree && "unselected.txt" in tree && "remote.txt" in tree)
    }

    @Test
    fun `sync conflict aborts rebase and preserves local commit`() {
        assumeTrue(File("/usr/bin/git").canExecute() && File("/bin/bash").canExecute())
        val (remote, work) = seededRemote()
        val other = otherClone(remote)
        File(other, "hello.txt").writeText("remote version\n")
        run(other, "git", "commit", "-qam", "remote change", env = env())
        run(other, "git", "push", "-q", env = env())
        File(work, "hello.txt").writeText("local version\n")
        val script = File(temp.root, "conflict.sh").apply {
            writeText(gitCommitAndPushScript("local change", "/nonexistent/gh"))
        }
        val (exit, output) = run(work, "/bin/bash", script.absolutePath, env = env())
        assertEquals(output, 2, exit)
        assertTrue("تعارض" in output)
        assertEquals("local version\n", File(work, "hello.txt").readText())
        val (_, log) = run(work, "git", "log", "-1", "--format=%s", env = env())
        assertEquals("local change", log.trim())
    }
}
