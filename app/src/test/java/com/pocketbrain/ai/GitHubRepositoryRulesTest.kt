package com.pocketbrain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubRepositoryRulesTest {
    @Test fun acceptsOwnerRepositoryPair() {
        assertEquals("owner" to "repo", GitHubRepositoryRules.parseRepository(" owner/repo "))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMalformedRepository() { GitHubRepositoryRules.parseRepository("owner/repo/extra") }

    @Test fun rejectsTraversalAndBackslashPaths() {
        assertEquals("src/Main.kt", GitHubRepositoryRules.validatePath("src/Main.kt"))
        assertTrue(runCatching { GitHubRepositoryRules.validatePath("../secret") }.isFailure)
        assertTrue(runCatching { GitHubRepositoryRules.validatePath("src\\\\..\\\\secret") }.isFailure)
        assertTrue(runCatching { GitHubRepositoryRules.validatePath("") }.isFailure)
    }

    @Test fun protectsWorkflowFilesFromDirectWrites() {
        assertTrue(GitHubRepositoryRules.isProtectedWorkflowPath(".github/workflows/build.yml"))
        assertTrue(GitHubRepositoryRules.isProtectedWorkflowPath(".GITHUB/WORKFLOWS/test.yml"))
        assertFalse(GitHubRepositoryRules.isProtectedWorkflowPath("app/src/MainActivity.kt"))
    }
}
