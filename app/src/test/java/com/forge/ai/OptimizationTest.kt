package com.forge.ai

import com.forge.ai.domain.agent.batchText
import com.forge.ai.workspace.Project
import com.forge.ai.data.local.WorkspaceRepository
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OptimizationTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun burstIsLosslessAndFirstChunkIsImmediate() = runTest {
        val source = List(1024) { "delta-$it " }
        val updates = source.asFlow().batchText().toList()
        assertEquals(source.first(), updates.first())
        assertEquals(source.joinToString(""), updates.joinToString(""))
        assertTrue(updates.size < 32)
        println("Burst: ${source.size} chunks, ${updates.size} UI updates")
    }

    @Test fun partialTextPrecedesTransportError() = runTest {
        val updates = mutableListOf<String>()
        val error = runCatching {
            flow { emit("first"); emit("second"); emit("third"); throw IOException() }
                .batchText().toList(updates)
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertEquals("firstsecondthird", updates.joinToString(""))
    }

    @Test fun stoppingCancelsProducer() = runTest {
        var stopped = false
        val first = flow {
            try { emit("one"); awaitCancellation() } finally { stopped = true }
        }.batchText().first()
        assertEquals("one", first)
        assertTrue(stopped)
    }

    @Test fun failedCopyRemovesOnlyItsOwnDestination() {
        val source = tmp.newFolder("source")
        val nested = File(source, "nested").apply { mkdir() }
        val existing = tmp.newFile("keep.txt").apply { writeText("preserve") }
        Files.createSymbolicLink(File(nested, "blocked").toPath(), existing.toPath())
        val project = Project(tmp.root)
        assertThrows(IllegalArgumentException::class.java) { project.manage("Copy","source","copy") }
        assertFalse(File(tmp.root,"copy").exists())
        assertEquals("preserve",existing.readText())
        assertTrue(nested.exists())
    }

    @Test fun searchSkipsOversizedContentButKeepsPathMatches() {
        val root = tmp.newFolder("project")
        val file = File(root,"large.txt")
        file.writeText("needle")
        java.io.RandomAccessFile(file,"rw").use { it.setLength(3L * 1024 * 1024) }
        val project = Project(root)
        assertTrue(project.search("needle").isEmpty())
        assertEquals("large.txt",project.search("large").single().path)
        assertThrows(IllegalArgumentException::class.java) { project.read("large.txt") }
    }

    @Test fun projectDeleteDoesNotFollowDirectoryLinks() = runTest {
        val root = tmp.newFolder("delete")
        val repo = WorkspaceRepository(root)
        val project = File(root, "workspace/project").apply { mkdir() }
        val outside = tmp.newFolder("outside")
        val keep = File(outside, "keep.txt").apply { writeText("safe") }
        Files.createSymbolicLink(File(project, "alias").toPath(), outside.toPath())
        assertFalse(repo.deleteFile("project/alias/keep.txt"))
        assertTrue(repo.deleteProject("project"))
        assertEquals("safe", keep.readText())
    }

    @Test fun archiveRoundTripSkipsLinksAndPreservesExistingFiles() = runTest {
        val root = tmp.newFolder("archive")
        val repo = WorkspaceRepository(root)
        val dir = File(root, "workspace")
        val outside = tmp.newFile("private.txt").apply { writeText("outside") }
        Files.createSymbolicLink(File(dir, "link").toPath(), outside.toPath())
        repo.writeFile("a.txt", "original").getOrThrow()
        val output = ByteArrayOutputStream()
        repo.exportZip(output)
        val bytes = output.toByteArray()
        ZipInputStream(bytes.inputStream()).use {
            assertEquals("a.txt", it.nextEntry.name)
            assertNull(it.nextEntry)
        }
        val dest = WorkspaceRepository(tmp.newFolder("import"))
        assertEquals(1, dest.importZip(bytes.inputStream()))
        assertEquals("original", dest.readFile("a.txt").getOrThrow())
        dest.writeFile("a.txt", "changed").getOrThrow()
        assertEquals(0, dest.importZip(bytes.inputStream()))
        assertEquals("changed", dest.readFile("a.txt").getOrThrow())
    }
}
