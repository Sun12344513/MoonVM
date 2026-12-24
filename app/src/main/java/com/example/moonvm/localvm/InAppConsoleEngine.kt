package com.example.moonvm.localvm

import com.example.moonvm.auth.LocalAccount
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ShellExecResult(
    val output: String,
    val nextCwd: File,
    val nextUser: String,
    val clearScreen: Boolean = false
)

/**
 * Real pure-Kotlin interactive shell operating on an InAppVm's persistent rootfs directory.
 * Never downloads external executables (.dex/.so) and requires zero Termux or root permissions.
 */
class InAppConsoleEngine(
    private val vm: InAppVm,
    private val rootDir: File,
    private val accountsProvider: () -> List<LocalAccount>
) {
    private val startedAt = System.currentTimeMillis()
    private val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    fun prompt(cwd: File, currentUser: String): String {
        val rel = relativeVirtualPath(cwd)
        val host = vm.name.replace(Regex("[^a-zA-Z0-9-]"), "-").lowercase().ifBlank { "moonvm" }
        val sym = if (currentUser == "root") "#" else "$"
        return "$currentUser@$host:$rel$sym "
    }

    fun relativeVirtualPath(dir: File): String {
        val r = rootDir.canonicalPath
        val c = dir.canonicalPath
        if (c == r) return "/"
        return if (c.startsWith(r + File.separator)) "/" + c.removePrefix(r + File.separator).replace('\\', '/') else "/"
    }

    fun execute(rawLine: String, cwd: File, currentUser: String): ShellExecResult {
        val line = rawLine.trim()
        if (line.isEmpty()) return ShellExecResult("", cwd, currentUser)

        // Handle simple redirection `echo text > file` or `>> file`
        val appendMatch = Regex("^echo\\s+(.*?)\\s*>>\\s*(\\S+)$").find(line)
        if (appendMatch != null) {
            val text = appendMatch.groupValues[1].trim().removeSurrounding("\"").removeSurrounding("'")
            val target = resolvePath(cwd, appendMatch.groupValues[2])
                ?: return ShellExecResult("sh: path escapes VM rootfs", cwd, currentUser)
            target.parentFile?.mkdirs()
            target.appendText(text + "\n")
            return ShellExecResult("", cwd, currentUser)
        }
        val writeMatch = Regex("^echo\\s+(.*?)\\s*>\\s*(\\S+)$").find(line)
        if (writeMatch != null) {
            val text = writeMatch.groupValues[1].trim().removeSurrounding("\"").removeSurrounding("'")
            val target = resolvePath(cwd, writeMatch.groupValues[2])
                ?: return ShellExecResult("sh: path escapes VM rootfs", cwd, currentUser)
            target.parentFile?.mkdirs()
            target.writeText(text + "\n")
            return ShellExecResult("", cwd, currentUser)
        }

        val tokens = tokenize(line)
        val cmd = tokens.firstOrNull().orEmpty()
        val args = tokens.drop(1)

        return when (cmd) {
            "clear" -> ShellExecResult("", cwd, currentUser, clearScreen = true)
            "help" -> ShellExecResult(
                """
                MoonVM In-App Sandboxed Shell (No Termux Required)
                Commands:
                  ls [path]         cd [path]        pwd
                  mkdir <dir>       touch <file>     rm [-r] <path>
                  cp <src> <dst>    mv <src> <dst>   cat <file>
                  head/tail <file>  echo <txt> [>|>> file]
                  grep <pat> <file> find [name]      uname [-a]
                  whoami            id               users
                  su <user|root|administrator>
                  date              uptime           free
                  df                env              ps
                  clear             help
                Note: This VM runs directly inside app storage (${vm.diskGb} GB quota label).
                For full OS GUI/QEMU kernel emulation, use the Termux + QEMU host mode.
                """.trimIndent(),
                cwd,
                currentUser
            )
            "pwd" -> ShellExecResult(relativeVirtualPath(cwd), cwd, currentUser)
            "whoami" -> ShellExecResult(currentUser, cwd, currentUser)
            "id" -> {
                val acc = accountsProvider().firstOrNull { it.username == currentUser }
                val role = acc?.role?.cliName ?: if (currentUser == "root") "root" else "user"
                val uid = when (role) {
                    "root" -> 0
                    "administrator" -> 100
                    else -> 1000
                }
                ShellExecResult("uid=$uid($currentUser) gid=$uid($role) groups=$uid($role)", cwd, currentUser)
            }
            "users" -> {
                val names = (listOf("root") + accountsProvider().map { "${it.username}(${it.role.cliName})" }).distinct()
                ShellExecResult(names.joinToString("  "), cwd, currentUser)
            }
            "su" -> {
                val target = args.firstOrNull() ?: "root"
                val allowed = target == "root" || target == "administrator" || target == "user" ||
                    accountsProvider().any { it.username == target }
                if (allowed) ShellExecResult("Switched identity to '$target'.", cwd, target)
                else ShellExecResult("su: unknown user '$target'. Check 'users' or create in Settings -> Accounts.", cwd, currentUser)
            }
            "uname" -> ShellExecResult(
                if (args.contains("-a")) "MoonVM-InApp ${vm.name} ${vm.osPreset} ${vm.architecture} sandboxed-kotlin"
                else "MoonVM-InApp ${vm.architecture}",
                cwd,
                currentUser
            )
            "date" -> ShellExecResult(dateFmt.format(Date()), cwd, currentUser)
            "uptime" -> {
                val sec = (System.currentTimeMillis() - startedAt) / 1000L
                ShellExecResult("up ${sec / 60}m ${sec % 60}s (in-app runtime)", cwd, currentUser)
            }
            "free" -> ShellExecResult(
                "              total        used        free\n" +
                    "Mem:        ${vm.ramMb} MB      ~${(vm.ramMb * 0.15).toInt()} MB      ~${(vm.ramMb * 0.85).toInt()} MB",
                cwd,
                currentUser
            )
            "df" -> {
                val usedBytes = rootDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                val usedMb = usedBytes / 1048576.0
                ShellExecResult(
                    String.format(Locale.US, "Filesystem   Size     Used\nmoonvm-vfs   %d GB    %.2f MB   /", vm.diskGb, usedMb),
                    cwd,
                    currentUser
                )
            }
            "env" -> ShellExecResult(
                "USER=$currentUser\nHOME=${if (currentUser == "root") "/root" else "/home/$currentUser"}\n" +
                    "OS=${vm.osPreset}\nARCH=${vm.architecture}\nAUDIO=${if (vm.audioEnabled) "enabled" else "muted"}\n" +
                    "MODE=IN_APP_NO_TERMUX",
                cwd,
                currentUser
            )
            "ps" -> ShellExecResult(
                "PID   USER       CMD\n  1   root       moonvm-inapp-init\n 42   $currentUser  kotlin-shell",
                cwd,
                currentUser
            )
            "echo" -> ShellExecResult(args.joinToString(" "), cwd, currentUser)
            "ls" -> {
                val targetArg = args.firstOrNull { !it.startsWith("-") } ?: "."
                val target = resolvePath(cwd, targetArg)
                    ?: return ShellExecResult("ls: invalid path '$targetArg'", cwd, currentUser)
                if (!target.exists()) return ShellExecResult("ls: cannot access '$targetArg': No such file or directory", cwd, currentUser)
                val items = if (target.isDirectory) target.listFiles()?.toList().orEmpty() else listOf(target)
                val sorted = items.sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
                val longFmt = args.any { it.contains("l") }
                val out = if (longFmt) {
                    sorted.joinToString("\n") { f ->
                        val type = if (f.isDirectory) "d" else "-"
                        val size = if (f.isDirectory) 4096L else f.length()
                        "${type}rwxr-xr-x $size\t${f.name}"
                    }
                } else {
                    sorted.joinToString("  ") { if (it.isDirectory) "${it.name}/" else it.name }
                }
                ShellExecResult(out, cwd, currentUser)
            }
            "cd" -> {
                val targetArg = args.firstOrNull() ?: if (currentUser == "root") "/root" else "/home/${vm.defaultUser}"
                val target = resolvePath(cwd, targetArg)
                    ?: return ShellExecResult("cd: path escapes VM rootfs", cwd, currentUser)
                if (!target.exists()) target.takeIf { targetArg.startsWith("/home") }?.mkdirs()
                if (!target.exists() || !target.isDirectory) {
                    ShellExecResult("cd: '$targetArg': No such directory", cwd, currentUser)
                } else {
                    ShellExecResult("", target, currentUser)
                }
            }
            "mkdir" -> {
                if (args.isEmpty()) return ShellExecResult("mkdir: missing operand", cwd, currentUser)
                val errs = mutableListOf<String>()
                args.filterNot { it.startsWith("-") }.forEach { a ->
                    val target = resolvePath(cwd, a)
                    if (target == null) errs += "mkdir: invalid path '$a'"
                    else target.mkdirs()
                }
                ShellExecResult(errs.joinToString("\n"), cwd, currentUser)
            }
            "touch" -> {
                if (args.isEmpty()) return ShellExecResult("touch: missing file operand", cwd, currentUser)
                args.forEach { a ->
                    val target = resolvePath(cwd, a) ?: return@forEach
                    target.parentFile?.mkdirs()
                    if (!target.exists()) target.createNewFile()
                }
                ShellExecResult("", cwd, currentUser)
            }
            "rm" -> {
                val recursive = args.any { it.contains("r") || it.contains("R") }
                val targets = args.filterNot { it.startsWith("-") }
                if (targets.isEmpty()) return ShellExecResult("rm: missing operand", cwd, currentUser)
                val errs = mutableListOf<String>()
                targets.forEach { a ->
                    val target = resolvePath(cwd, a)
                    if (target == null || target.canonicalPath == rootDir.canonicalPath) {
                        errs += "rm: refusing to remove '$a'"
                    } else if (!target.exists()) {
                        errs += "rm: cannot remove '$a': No such file or directory"
                    } else if (target.isDirectory && !recursive) {
                        errs += "rm: '$a' is a directory (use rm -r)"
                    } else {
                        target.deleteRecursively()
                    }
                }
                ShellExecResult(errs.joinToString("\n"), cwd, currentUser)
            }
            "cp" -> {
                if (args.size < 2) return ShellExecResult("cp: usage cp <src> <dst>", cwd, currentUser)
                val src = resolvePath(cwd, args[0]) ?: return ShellExecResult("cp: invalid source", cwd, currentUser)
                val dst = resolvePath(cwd, args[1]) ?: return ShellExecResult("cp: invalid dest", cwd, currentUser)
                if (!src.exists()) return ShellExecResult("cp: '${args[0]}' not found", cwd, currentUser)
                dst.parentFile?.mkdirs()
                src.copyRecursively(dst, overwrite = true)
                ShellExecResult("", cwd, currentUser)
            }
            "mv" -> {
                if (args.size < 2) return ShellExecResult("mv: usage mv <src> <dst>", cwd, currentUser)
                val src = resolvePath(cwd, args[0]) ?: return ShellExecResult("mv: invalid source", cwd, currentUser)
                val dst = resolvePath(cwd, args[1]) ?: return ShellExecResult("mv: invalid dest", cwd, currentUser)
                if (!src.exists()) return ShellExecResult("mv: '${args[0]}' not found", cwd, currentUser)
                dst.parentFile?.mkdirs()
                if (!src.renameTo(dst)) {
                    src.copyRecursively(dst, overwrite = true)
                    src.deleteRecursively()
                }
                ShellExecResult("", cwd, currentUser)
            }
            "cat" -> {
                val a = args.firstOrNull() ?: return ShellExecResult("cat: missing file", cwd, currentUser)
                val target = resolvePath(cwd, a) ?: return ShellExecResult("cat: invalid path", cwd, currentUser)
                if (!target.exists() || target.isDirectory) ShellExecResult("cat: '$a': cannot read file", cwd, currentUser)
                else ShellExecResult(target.readText().take(16000), cwd, currentUser)
            }
            "head" -> {
                val a = args.lastOrNull() ?: return ShellExecResult("head: missing file", cwd, currentUser)
                val target = resolvePath(cwd, a) ?: return ShellExecResult("head: invalid path", cwd, currentUser)
                if (!target.exists() || target.isDirectory) ShellExecResult("head: '$a': cannot read file", cwd, currentUser)
                else ShellExecResult(target.readLines().take(15).joinToString("\n"), cwd, currentUser)
            }
            "tail" -> {
                val a = args.lastOrNull() ?: return ShellExecResult("tail: missing file", cwd, currentUser)
                val target = resolvePath(cwd, a) ?: return ShellExecResult("tail: invalid path", cwd, currentUser)
                if (!target.exists() || target.isDirectory) ShellExecResult("tail: '$a': cannot read file", cwd, currentUser)
                else ShellExecResult(target.readLines().takeLast(15).joinToString("\n"), cwd, currentUser)
            }
            "grep" -> {
                if (args.size < 2) return ShellExecResult("grep: usage grep <pattern> <file>", cwd, currentUser)
                val target = resolvePath(cwd, args[1]) ?: return ShellExecResult("grep: invalid path", cwd, currentUser)
                if (!target.exists() || target.isDirectory) return ShellExecResult("grep: '${args[1]}': not a file", cwd, currentUser)
                val matches = target.readLines().filter { it.contains(args[0], ignoreCase = true) }
                ShellExecResult(matches.joinToString("\n"), cwd, currentUser)
            }
            "find" -> {
                val filter = args.firstOrNull().orEmpty()
                val found = cwd.walkTopDown().maxDepth(4)
                    .filter { filter.isEmpty() || it.name.contains(filter, ignoreCase = true) }
                    .take(100)
                    .map { relativeVirtualPath(it) }
                    .toList()
                ShellExecResult(found.joinToString("\n"), cwd, currentUser)
            }
            else -> ShellExecResult("$cmd: command not found (type 'help' for built-in commands)", cwd, currentUser)
        }
    }

    private fun resolvePath(cwd: File, raw: String): File? {
        val candidate = if (raw.startsWith("/")) File(rootDir, raw.removePrefix("/")) else File(cwd, raw)
        val canon = runCatching { candidate.canonicalFile }.getOrNull() ?: return null
        val rootCanon = rootDir.canonicalFile
        return if (canon.path == rootCanon.path || canon.path.startsWith(rootCanon.path + File.separator)) canon else null
    }

    private fun tokenize(input: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuote: Char? = null
        for (ch in input) {
            when {
                inQuote != null -> {
                    if (ch == inQuote) inQuote = null else cur.append(ch)
                }
                ch == '"' || ch == '\'' -> inQuote = ch
                ch.isWhitespace() -> {
                    if (cur.isNotEmpty()) { out.add(cur.toString()); cur.clear() }
                }
                else -> cur.append(ch)
            }
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }
}
