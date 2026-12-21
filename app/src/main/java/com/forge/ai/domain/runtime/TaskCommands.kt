package com.forge.ai.domain.runtime

import com.forge.ai.domain.agent.AgentEvent
import com.forge.ai.domain.agent.UnifiedExecutionRuntime
import com.forge.ai.domain.model.*
import com.forge.ai.domain.tools.NativeEditingEngine
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File
import java.util.UUID

data class TaskInput(val command:String,val files:List<File> = emptyList())
data class TaskOutput(val task:String,val artifact:String="",val filename:String="",val failed:Boolean=false)

class TaskCommands(private val store:File, private val scheduler:UnifiedExecutionRuntime,
                   private val settings:()->Worker,private val client:SandboxClient=SandboxClient()) {
    companion object {
        val verbs=setOf("/project","/files","/read","/write","/delete","/zip","/save","/run","/check","/repair","/pdf")
        fun requested(query:String)=query.substringBefore(' ').substringBefore('\n') in verbs
        fun plan(command:String):String {
            val verify="""set -e
                |if [ -f Makefile ]; then make test
                |elif [ -f package.json ]; then npm test
                |elif [ -f pyproject.toml ] || [ -f requirements.txt ] || find . -name '*.py' -print -quit | grep -q .; then
                |  python3 -m compileall -q .
                |  python3 -m unittest discover -v
                |else echo 'No supported test entry point detected' >&2; exit 64; fi""".trimMargin()
            return when(command.substringBefore(' ')) {
                "/check" -> verify
                "/repair" -> """set -e
                    |if [ -f package.json ]; then npm run lint -- --fix
                    |elif [ -f Makefile ]; then make fix
                    |elif [ -f .venv/bin/ruff ]; then .venv/bin/ruff check --fix .
                    |else echo 'No supported project fixer detected' >&2; exit 64; fi
                    |""".trimMargin()+verify
                "/pdf" -> {
                    val path=command.removePrefix("/pdf ").trim()
                    require(path.matches(Regex("[a-zA-Z0-9_ ./-]+[.]pdf",RegexOption.IGNORE_CASE)) &&
                        path.split('/').none { it==".." || it.isEmpty() })
                    "pdftotext './$path' -"
                }
                else -> command.removePrefix("/run ").substringBefore("\n---stdin---\n")
            }
        }
    }

    fun execute(input:TaskInput,previous:String,approve:suspend (McpPendingApproval)->Boolean,
                publish:(TaskOutput)->Unit):Flow<AgentEvent> =
        scheduler.run("task",retryPredicate={false}) { flow {
            check(scheduler.toolsEnabled()) { "Enable tool access before using tasks." }
            val action=input.command.trimStart()
            val verb=action.substringBefore(' ').substringBefore('\n')
            val arg=action.substringAfter(' ',"")
            val fresh=input.files.isNotEmpty() || previous.isEmpty() || verb=="/project"
            fun newTask()=TaskFiles(store,UUID.randomUUID().toString())
            val task=if(fresh) newTask() else TaskFiles(store,previous)
            if(fresh) {
                emit(AgentEvent.Status("Validating project files…"))
                task.import(input.files)
            }
            publish(TaskOutput(task.id))
            val started=System.nanoTime()
            val log=ToolExecutionLog(toolName="Tasks · "+if(verb in verbs) verb.drop(1) else "import",argumentsJson="{}")
            val saved=CompletableDeferred<Boolean>()
            emit(AgentEvent.ToolStarted(log,saved))
            check(saved.await()) { "Unable to save the task checkpoint." }
            suspend fun confirm(label:String,details:String) {
                check(approve(McpPendingApproval("Task approval",label,details))) { "Not approved. Operation stopped." }
                currentCoroutineContext().ensureActive()
                check(scheduler.toolsEnabled()) { "Tools disabled." }
            }
            var failed=false
            val report=try {
                when(verb) {
                    "/read" -> task.tools.readFile(arg.trim()).let { check(!it.isError) { it.output }; it.output }
                    "/write","/delete" -> {
                        val path=arg.substringBefore('\n').trim()
                        require(path.isNotBlank() && !path.startsWith('/') && ".." !in path.split('/'))
                        val editor=NativeEditingEngine(task.tools,File(task.root,"recovery"))
                        val before=editor.snapshot(path)
                        val value=if(verb=="/write") {
                            require('\n' in arg) { "Use /write path followed by a new line and the file content." }
                            arg.substringAfter('\n')
                        } else null
                        require(value!=null || before.exists)
                        val change=editor.propose(path,value,before.revision)
                        val increase=(value?.toByteArray()?.size ?: 0)-before.text.toByteArray().size
                        val entries=task.inventory()
                        require(entries.sumOf { it.length() }+increase<=TaskFiles.MAX_TOTAL &&
                            (before.exists || entries.size<TaskFiles.MAX_FILES))
                        confirm("Change project file",change.diff)
                        val after=editor.commit(change)
                        check(after.exists==(value!=null) && after.text==value.orEmpty())
                        "Verified change\n"+change.diff.take(4000)
                    }
                    "/save","/zip" -> {
                        val file=if(verb=="/zip") task.export() else {
                            val source=task.tools.resolveSafePath(arg.trim())
                            require(source.isFile && source in task.inventory()) { "Choose a project file" }
                            File(task.root,UUID.randomUUID().toString()+".bin").also { source.copyTo(it) }
                        }
                        val name=if(verb=="/zip") "project.zip" else File(arg.trim()).name
                        publish(TaskOutput(task.id,file.name,name))
                        "Ready to save $name · ${file.length()} bytes"
                    }
                    "/run","/check","/repair","/pdf" -> {
                        val worker=settings()
                        val cmd=plan(action)
                        val stdin=action.substringAfter("\n---stdin---\n","")
                        require(cmd.isNotBlank() && action!="/run")
                        val entries=task.inventory()
                        require(entries.none { it.name==".env" || it.name.startsWith(".env.") ||
                            it.name in setOf(".npmrc",".netrc","id_rsa","id_ed25519","credentials.json") ||
                            it.extension.lowercase() in setOf("pem","p12","jks","keystore","key") }) {
                            "Remove secret-bearing files before uploading."
                        }
                        confirm("Upload and run on ${worker.origin}",
                            "All ${entries.size} files in this task will leave the device. Review for secrets. Code may modify or delete files in the copy. No network. 90 s limit.\n\n$cmd\n\nstdin (${stdin.length} characters)\n$stdin\n\n"+
                                entries.joinToString("\n") { it.relativeTo(task.work).invariantSeparatorsPath })
                        val zip=task.export()
                        val received=File.createTempFile("reply-",".zip",task.root)
                        try {
                            val result=client.run(worker,zip,received,cmd,stdin,90) { emit(AgentEvent.Status(it)) }
                            failed=result.exit!=0 || result.timeout
                            val next=newTask()
                            next.import(listOf(received),returned=true)
                            val archive=next.export()
                            publish(TaskOutput(next.id,archive.name,"result.zip",failed))
                            "Exit ${result.exit}"+(if(result.timeout) " · timed out" else "")+
                                " · ${result.total} file changes\n"+result.changes.joinToString("\n")+
                                "\n\nWorker output (untrusted)\n"+result.log
                        } finally { zip.delete(); received.delete() }
                    }
                    else -> task.describe()+"\n\nUse /read path, /write path, /check, /run command, /save path or /zip."+
                        if(action.isNotBlank() && verb !in verbs) "\nProject imported. No command executed." else ""
                }
            } catch(cancel:CancellationException) { throw cancel }
              catch(e:Exception) {
                  failed=true
                  "Task stopped · "+(e.message ?: e.javaClass.simpleName).take(300)
              }
            val safe=report.lines().joinToString("\n") { line ->
                if(line.isBlank() || MemoryPromptFormatter.safe(line))
                    com.forge.ai.domain.team.ForgeTeamToolGuard.scrubSecrets(line) else "[redacted]"
            }
            emit(AgentEvent.ToolFinished(log.copy(output=safe.take(1200),
                status=if(failed) ToolStatus.ERROR else ToolStatus.SUCCESS,durationMs=(System.nanoTime()-started)/1000000)))
            if(failed) emit(AgentEvent.Error(safe)) else emit(AgentEvent.FinalContent(safe))
        } }
}
