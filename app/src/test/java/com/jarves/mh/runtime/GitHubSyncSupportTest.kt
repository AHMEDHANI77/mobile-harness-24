package com.jarves.mh.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GitHubSyncSupportTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun parsesGitHubRemotes() {
        assertEquals("AHMEDHANI77/xmltest", parseGitHubRemote("https://github.com/AHMEDHANI77/xmltest.git"))
        assertEquals("owner/repo", parseGitHubRemote("git@github.com:owner/repo.git"))
        assertNull(parseGitHubRemote("https://example.com/owner/repo.git"))
        assertNull(parseGitHubRemote(null))
    }

    @Test fun parsesActionsRunAndScope() {
        val run = parseGitHubActionsRun(
            """[{"databaseId":42,"status":"completed","conclusion":"success","workflowName":"Android CI","headBranch":"main","headSha":"abc","url":"https://example.test/42","createdAt":"2026-12-16"}]""",
        )
        assertEquals(42L, run?.id)
        assertTrue(run!!.isSuccess)
        assertEquals(true, githubAuthHasWorkflowScope("Token scopes: 'repo', 'workflow'"))
        assertEquals(false, githubAuthHasWorkflowScope("Token scopes: 'repo'"))
        assertNull(githubAuthHasWorkflowScope("logged in"))
    }

    @Test fun workflowHandlesMissingWrapperAndNestedProject() {
        val yaml = androidActionsWorkflow("app-project")
        assertTrue("working-directory: app-project" in yaml)
        assertTrue("gradle/actions/setup-gradle" in yaml)
        assertTrue("if [ -x ./gradlew ]" in yaml)
        assertTrue("app-project/app/build/outputs/apk/debug/*.apk" in yaml)
    }

    @Test fun gitignoreMergeKeepsUserEntriesAndWorkflowNotOverwritten() {
        val root = temp.newFolder("project")
        File(root, ".gitignore").writeText("my-secret.txt\nbuild/\n")
        val workflow = File(root, ".github/workflows/android.yml")
        workflow.parentFile!!.mkdirs()
        workflow.writeText("custom")
        assertEquals("workflow-exists", installAndroidGitHubFiles(root))
        assertEquals("custom", workflow.readText())
        val ignore = File(root, ".gitignore").readText()
        assertTrue("my-secret.txt" in ignore)
        assertEquals(1, ignore.lineSequence().count { it == "build/" })
        assertTrue("local.properties" in ignore)
        // The ~584 MB stack backup must never be synced to GitHub (>100 MB limit).
        assertTrue("android-stack-backup.tar.gz" in ignore)
        assertTrue("*.tar.gz" in ignore)
        assertFalse(isValidGitHubRepoName("../bad"))
        assertTrue(isValidGitHubRepoName("xml-test_2"))
    }
}
