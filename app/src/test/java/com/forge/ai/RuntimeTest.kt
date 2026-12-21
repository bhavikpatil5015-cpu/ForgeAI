package com.forge.ai

import com.forge.ai.domain.agent.*
import com.forge.ai.domain.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.*
import java.util.UUID
import java.util.zip.*

class RuntimeTest {
    @get:Rule val tmp=TemporaryFolder()
    private fun task()=TaskFiles(tmp.root,UUID.randomUUID().toString())
    private fun zip(vararg names:String, size:Int=1)=tmp.newFile(UUID.randomUUID().toString()+".zip").also {
        ZipOutputStream(it.outputStream()).use { z ->
            names.forEach { path ->
                z.putNextEntry(ZipEntry(path))
                val data=ByteArray(8192)
                repeat(size/8192) { z.write(data) }
                z.write(data,0,size%8192)
                z.closeEntry()
            }
        }
    }
    private suspend fun rejected(file:File) {
        val t=task()
        assertTrue(runCatching { t.import(listOf(file)) }.isFailure)
        assertFalse(t.root.exists())
    }
    @Test fun archiveDefense()=runBlocking {
        for(p in listOf("../escape","/etc/file","C:/outside","a/../../c","a\\b","bad/","a/.forge-private"))
            rejected(zip(p))
        rejected(zip("a","./a"))
        rejected(zip("huge",size=26*1024*1024))
        assertFalse(File(tmp.root,"escape").exists())
    }
    @Test fun roundtrip()=runBlocking {
        val t=task()
        t.import(listOf(zip("app/package.json","app/lib/code.js")))
        assertTrue(t.describe().contains("Node.js"))
        val copy=task()
        copy.import(listOf(t.export()),true)
        assertEquals(2,copy.inventory().size)
        copy.inventory().first().delete()
        assertEquals(2,t.inventory().size)
    }
    @Test fun gzip()=runBlocking {
        val src=tmp.newFile("sample.csv.gz")
        GZIPOutputStream(src.outputStream()).use { it.write("a,b".toByteArray()) }
        val t=task()
        t.import(listOf(src))
        assertEquals("a,b",t.inventory().single().readText())
    }
    @Test fun tar()=runBlocking {
        val src=tmp.newFile("app.tar")
        val bytes=ByteArray(2048)
        fun set(pos:Int,text:String)=text.toByteArray().copyInto(bytes,pos)
        set(0,"dir/file.txt")
        set(124,"00000000001")
        bytes[512]=65
        for(type in listOf("0","2","1")) {
            set(156,type)
            set(148,"        ")
            set(148,bytes.take(512).sumOf { it.toInt() }.toString(8))
            src.writeBytes(bytes)
            if(type=="0") {
                val t=task()
                t.import(listOf(src))
                assertEquals("A",t.inventory().single().readText())
            } else rejected(src)
        }
        bytes[0]=66
        src.writeBytes(bytes)
        rejected(src)
    }
    @Test fun approvalsAndExports()=runBlocking {
        val t=task()
        t.import(emptyList())
        val commands=TaskCommands(tmp.root,UnifiedExecutionRuntime(),{ error("No remote") })
        var result:TaskOutput?=null
        suspend fun send(text:String,yes:Boolean)=commands.execute(TaskInput(text),t.id,{yes},{result=it})
            .onEach { if(it is AgentEvent.ToolStarted) it.persisted?.complete(true) }.toList().last()
        assertTrue(send("/write x.txt\nhello",true).toString(),t.inventory().size==1)
        assertTrue(send("/delete x.txt",false) is AgentEvent.Error)
        assertEquals("hello",t.inventory().single().readText())
        assertTrue(send("/zip",true) is AgentEvent.FinalContent)
        assertTrue(File(t.root,result!!.artifact).isFile)
        assertTrue(send("/delete x.txt",true) is AgentEvent.FinalContent)
        assertTrue(t.inventory().isEmpty())
    }
    @Test fun noExecutionWhenDenied()=runBlocking {
        val t=task()
        t.import(emptyList())
        var seen=false
        val runner=TaskCommands(tmp.root,UnifiedExecutionRuntime(),{ Worker.validate("https://example.org","a".repeat(42)) })
        val last=runner.execute(TaskInput("/run echo test"),t.id,{ seen=it.argumentsJson.contains("echo test"); false },{})
            .onEach { if(it is AgentEvent.ToolStarted) it.persisted?.complete(true) }.toList().last()
        assertTrue(seen && last is AgentEvent.Error)
    }
    @Test fun cancellation()=runBlocking {
        val t=task()
        t.import(emptyList())
        val runner=TaskCommands(tmp.root,UnifiedExecutionRuntime(),{ error("offline") })
        val waiting=CompletableDeferred<Unit>()
        val job=launch {
            runner.execute(TaskInput("/write a\nb"),t.id,{ waiting.complete(Unit); awaitCancellation() },{})
                .collect { if(it is AgentEvent.ToolStarted) it.persisted?.complete(true) }
        }
        withTimeout(3000) { waiting.await() }
        job.cancelAndJoin()
        assertTrue(t.inventory().isEmpty())
    }
    @Test fun workerPolicy() {
        for(url in listOf("http://example.org","https://user@example.org","https://example.org/q"))
            assertTrue(runCatching { Worker.validate(url,"x".repeat(40)) }.isFailure)
        assertTrue(runCatching { TaskCommands.plan("/pdf a'; touch x;.pdf") }.isFailure)
        assertFalse(TaskCommands.plan("/run cat\n---stdin---\ninput").contains("input"))
    }
}
