package com.forge.ai.workspace

import com.forge.ai.domain.tools.*
import com.forge.ai.domain.cortex.*
import com.forge.ai.domain.model.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class ProjectTest {
    @get:Rule val tmp=TemporaryFolder()
    private val root get()=tmp.root
    private val project get()=Project(root)

    @Test fun reopenAndManage() {
        val p=project
        p.manage("New folder","src")
        p.manage("New file","src/a.kt")
        p.save("src/a.kt",p.read("src/a.kt"),"fun hello() {}")
        p.manage("Copy","src","backup")
        p.manage("Rename","backup","old")
        p.manage("Move","old/a.kt","b.kt")
        assertThrows(IllegalStateException::class.java) { p.manage("Copy","b.kt","src/a.kt") }
        p.manage("Delete","old")
        assertEquals(2,project.search("hello").size)
        assertEquals("b.kt",project.search("b.kt").single().path)
        p.manage("Delete","src")
        assertEquals("fun hello() {}",project.read("b.kt").text)
    }

    @Test fun conflictAndTabState() {
        val p=project
        val first=p.save("a",null,"\uFEFFx\r\n")
        val a=Tab("a",first)
        val b=Tab("b",p.save("b",null,"hello"))
        a.value="y\r\n"
        assertTrue(a.dirty)
        assertFalse(b.dirty)
        a.base=p.save("a",first,first.encode(a.value))
        assertEquals("\uFEFFy\r\n",a.base.raw)
        assertFalse(a.dirty)
        File(root,"a").writeText("external")
        assertThrows(IllegalStateException::class.java) { p.save("a",a.base,"overwrite") }
        assertEquals("external",p.read("a").text)
        File(root,"binary").writeBytes(byteArrayOf(-1))
        assertThrows(java.nio.charset.CharacterCodingException::class.java) { p.read("binary") }
    }

    @Test fun guardPathsAndSecrets() {
        val p=project
        for(path in listOf("../a","a/../b","/data","a\\b","a//b","content://x"))
            assertThrows(IllegalArgumentException::class.java) { p.read(path) }
        Files.createSymbolicLink(File(root,"link").toPath(),root.parentFile!!.toPath())
        assertThrows(IllegalArgumentException::class.java) { p.read("link/out") }
        assertTrue(p.list("").isEmpty())
        for(file in listOf(".env","a/.ssh/config","credentials.json","local.properties","key.pem"))
            assertFalse(shareable(file))
        assertThrows(IllegalArgumentException::class.java) { publicText("API_KEY = 'hidden'") }
    }

    @Test fun patchReviewAndPermissions() = runBlocking {
        val p=project
        val before=p.save("file",null,"one\ntwo")
        var active=true
        val tool=ProjectTool(WorkspaceTools(root).asAgentTools().single { it.name=="apply_patch" },p) { active }
        val args=buildJsonObject {
            put("path","file")
            put("expected_revision",before.revision)
            put("patch","@@ -2 +2 @@\n-two\n+three")
        }
        var approve=false
        val guarded=CentralToolPermissionManager({true},{_,a,_ ->
            assertTrue(tool.preview(a).contains("-two\n+three"))
            approve
        }).enforce(tool)
        assertTrue(guarded.execute(args).isBlocked)
        assertEquals(before,p.read("file"))
        approve=true
        assertFalse(guarded.execute(args).isError)
        assertEquals("one\nthree",p.read("file").text)
        assertTrue(runCatching { tool.execute(args) }.isFailure)
        active=false
        assertTrue(runCatching { tool.preview(args) }.isFailure)
    }

    @Test fun bundledGrammars() {
        val assets=File("src/main/assets")
        val provider=io.github.rosemoe.sora.langs.textmate.registry.provider.FileResolver {
            File(assets,it).inputStream()
        }
        val providers=io.github.rosemoe.sora.langs.textmate.registry.FileProviderRegistry.getInstance()
        providers.addFileProvider(provider)
        try {
            val registry=io.github.rosemoe.sora.langs.textmate.registry.GrammarRegistry.getInstance()
            val grammars=registry.loadGrammars("textmate/languages.json")
            assertEquals(11,grammars.map { it.scopeName }.distinct().size)
            for(grammar in grammars) assertTrue(grammar.tokenizeLine("var x = 42").tokens.isNotEmpty())
        } finally { providers.removeFileProvider(provider) }
    }

    @Test fun pickerOnlyPersistsGrantedAccess() {
        val read=android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
        val write=android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        assertEquals(read,treeFlags(read or android.content.Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION))
        assertEquals(read or write,treeFlags(read or write))
        assertThrows(IllegalArgumentException::class.java) { treeFlags(write) }
        assertThrows(IllegalArgumentException::class.java) { treeFlags(0) }
    }

    @Test fun projectToolsRequireAgentAndExplicitScope() {
        val request=CortexRequest(
            ChatSession(mode=ForgeMode.AGENT,messages=listOf(ChatMessage(role=MessageRole.USER,
                content="Fix the bug in src/App.kt"))),
            ForgeSettings(toolsAccess="On"),emptyList(),false,true,
            setOf("read_file","write_file","apply_patch","run_shell"),emptyMap(),projectOpen=true)
        fun choose(r:CortexRequest)=ToolSelector().select(r,Intent.Coding)
        assertEquals(setOf("read_file","write_file","apply_patch"),choose(request))
        assertTrue(choose(request.copy(projectOpen=false)).isEmpty())
        assertTrue(choose(request.copy(toolsEnabled=false)).isEmpty())
        assertTrue(choose(request.copy(session=request.session.copy(mode=ForgeMode.ASSISTANT))).isEmpty())
    }
}
