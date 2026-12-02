package com.v2ray.ang.core

import android.content.Context
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.util.LogUtil
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

/**
 * v2pher: runs the helper programs of the servers that need one, see [TunnelHelper]: the SSH helper, which opens a
 * SOCKS port over an SSH connection, and the clients of the two DNS tunnels, DNSTT and MasterDNS. They ship in the
 * app's native library folder and run as child processes of the daemon, as the Aether core does, see
 * [AetherCoreManager]; the app is left out of its own VPN, so what they send leaves the device directly.
 *
 * It starts the helpers of every such profile of the configuration about to run, and stops them with the cores, as
 * the desktop app's TunnelHelperManager does.
 */
object TunnelHelperManager {

    private const val TAG = "TunnelHelper"

    /** As the desktop waits for a tunnel's port: 48 looks, a quarter of a second apart. */
    private const val LISTEN_LOOKS = 48
    private const val LISTEN_POLL_MS = 250L
    private const val CONNECT_TIMEOUT_MS = 400
    private const val EXIT_WAIT_MS = 600L
    private const val EXIT_POLL_MS = 25L
    private const val WORK_DIR = "tunnel"

    /** One running helper: its process, what it was started for, and the files it reads. */
    private class Running(
        val key: String,
        val program: TunnelHelper.Program,
        val remarks: String,
        val process: Process,
        val files: List<File>,
    ) {
        @Volatile
        var stopping = false

        @Volatile
        var lastLine: String? = null
    }

    private val lock = Any()
    private val running = mutableListOf<Running>()

    /** Counted up by every stop, so that a start that was waiting meanwhile knows it is no longer wanted. */
    @Volatile
    private var generation = 0

    private var fileCounter = 0

    /** Where the files of the helpers go; known once a helper was started. */
    @Volatile
    private var workFolder: File? = null

    /**
     * Empties the working folder once no helper runs: the MasterDNS client writes files of its own beside its settings
     * (the resolvers it ranked), and the copy of the shipped resolver list is there too.
     */
    private fun purgeWorkFolder() {
        val folder = workFolder ?: return
        if (synchronized(lock) { running.isNotEmpty() }) return
        try {
            folder.listFiles()?.forEach { if (it.isFile) deleteQuietly(it) }
        } catch (e: Exception) {
            LogUtil.w(AppConfig.TAG, "$TAG: the working folder of the helpers could not be emptied", e)
        }
    }

    private fun binary(context: Context, program: TunnelHelper.Program): File =
        File(context.applicationInfo.nativeLibraryDir, program.file)

    /** Whether [program] came with this build of the app and can run on this device. */
    fun isSupported(context: Context, program: TunnelHelper.Program): Boolean = try {
        binary(context, program).let { it.isFile && it.canExecute() }
    } catch (_: Exception) {
        false
    }

    /** The first program [profile] needs that this build does not have; null when it has them all. */
    fun missingProgram(context: Context, profile: ProfileItem): TunnelHelper.Program? =
        TunnelHelper.programsOf(profile).firstOrNull { !isSupported(context, it) }

    /** Whether helpers run. */
    val isRunning: Boolean
        get() = synchronized(lock) { running.isNotEmpty() }

    /**
     * Starts the helpers of every profile among [profiles] that needs one, and waits briefly for each to listen.
     * Helpers that run already for the same profiles, as at a reload, stay. Returns null when all started, or what to
     * tell the user about the first that did not; nothing is left running then.
     *
     * [onExit] is told, with words for the screen, when a helper ends by itself later on.
     */
    fun startFor(context: Context, profiles: List<ProfileItem>, onExit: (message: String) -> Unit): String? {
        val needed = LinkedHashMap<String, ProfileItem>()
        profiles.filter { TunnelHelper.needsHelper(it) }.forEach { needed.getOrPut(TunnelHelper.keyOf(it)) { it } }

        val expected = needed.values.sumOf { TunnelHelper.programsOf(it).size }
        val stays = synchronized(lock) {
            running.isNotEmpty() &&
                running.size == expected &&
                running.all { isAlive(it.process) } &&
                running.map { it.key }.toSet() == needed.keys
        }
        if (stays) {
            LogUtil.i(AppConfig.TAG, "$TAG: the helpers of this configuration run already and stay")
            return null
        }
        val startedAt = generation
        // What ran is for other profiles, or part of it has ended: all of it goes, the ports chosen for what follows stay.
        stopProcesses(countUp = false)
        TunnelHelper.forgetPorts(keep = needed.keys)
        if (needed.isEmpty()) return null

        for ((key, profile) in needed) {
            val error = try {
                start(context, key, profile, startedAt, onExit)
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "$TAG: failed to start the helpers of a profile", e)
                TunnelHelper.notStartedMessage(TunnelHelper.programsOf(profile).firstOrNull() ?: TunnelHelper.Program.SSH, e.message ?: e.javaClass.simpleName)
            }
            if (error != null) {
                stopAll()
                return error
            }
            if (generation != startedAt) {
                // A stop came while this start waited; the stop owns what follows.
                stopProcesses(countUp = false)
                return null
            }
        }
        return null
    }

    /** Stops every helper and forgets the ports chosen for them. */
    fun stopAll() {
        stopProcesses(countUp = true)
        TunnelHelper.forgetPorts()
    }

    private fun stopProcesses(countUp: Boolean) {
        val ending = synchronized(lock) {
            if (countUp) generation++
            val all = running.toList()
            running.clear()
            all
        }
        if (ending.isEmpty()) return
        ending.forEach {
            it.stopping = true
            try {
                it.process.destroy()
            } catch (e: Exception) {
                LogUtil.w(AppConfig.TAG, "$TAG: the ${it.program.label} helper could not be asked to end", e)
            }
        }
        // A tunnel's port is the profile's own, so the next start needs it free: the end is waited for, briefly.
        if (!awaitUntil(EXIT_WAIT_MS) { ending.none { isAlive(it.process) } }) {
            ending.filter { isAlive(it.process) }.forEach {
                LogUtil.w(AppConfig.TAG, "$TAG: the ${it.program.label} helper did not end on request and is killed")
                try {
                    it.process.destroyForcibly()
                } catch (e: Exception) {
                    LogUtil.w(AppConfig.TAG, "$TAG: the ${it.program.label} helper could not be killed", e)
                }
            }
            awaitUntil(EXIT_WAIT_MS) { ending.none { isAlive(it.process) } }
        }
        ending.forEach { helper -> helper.files.forEach { deleteQuietly(it) } }
        purgeWorkFolder()
        LogUtil.i(AppConfig.TAG, "$TAG: stopped ${ending.size} helper(s)")
    }

    /** Starts the helpers of one profile, in their order; null when all listen or are given more time, else the message. */
    private fun start(context: Context, key: String, profile: ProfileItem, startedAt: Int, onExit: (String) -> Unit): String? {
        val kind = TunnelHelper.kindNameOf(profile).orEmpty()
        missingProgram(context, profile)?.let { return TunnelHelper.unavailableMessage(it) }

        val workDir = File(context.filesDir, WORK_DIR)
        if (!workDir.isDirectory && !workDir.mkdirs()) {
            return "$kind: its working folder could not be made."
        }
        workFolder = workDir
        val id = synchronized(lock) { "${key}_${++fileCounter}" }
        val masterDns = TunnelHelper.tunnelProgram(profile.tunnelKind) == TunnelHelper.Program.MASTER_DNS
        // MasterDNS needs a resolver list: the profile's own, else the one the build put into the assets.
        val shippedResolvers = if (masterDns && TunnelHelper.splitList(profile.tunnelResolvers).isEmpty()) {
            shippedResolversFile(context, workDir, id) ?: return TunnelHelper.NO_RESOLVERS
        } else {
            null
        }
        val plan = try {
            TunnelHelper.plan(
                profile = profile,
                socksPort = if (TunnelHelper.usesSshHelper(profile)) TunnelHelper.socksPortOf(profile) else 0,
                workDir = workDir.absolutePath,
                id = id,
                masterDnsBase = if (masterDns) shippedText(context, ".toml") else "",
                shippedResolvers = shippedResolvers?.absolutePath,
            )
        } catch (e: TunnelHelper.Problem) {
            shippedResolvers?.let { deleteQuietly(it) }
            return "$kind: ${e.message}"
        }

        for (command in plan.commands) {
            val error = run(context, key, profile.remarks, command, workDir, startedAt, onExit)
            if (error != null) return error
            if (generation != startedAt) return null
        }
        return null
    }

    /** Starts one helper and waits for its port as the desktop does; null when it listens or is given more time. */
    private fun run(
        context: Context,
        key: String,
        remarks: String,
        command: TunnelHelper.Command,
        workDir: File,
        startedAt: Int,
        onExit: (String) -> Unit,
    ): String? {
        val program = command.program
        val files = command.files.map { File(it.path) }
        val helper: Running
        try {
            command.files.forEach { writePrivate(File(it.path), it.content) }
            // The arguments hold no secret: the password is in the environment, keys are in files.
            LogUtil.i(AppConfig.TAG, "$TAG: starting the ${program.label} helper for \"$remarks\" on ${TunnelHelper.LOOPBACK}:${command.listenPort}")
            val builder = ProcessBuilder(listOf(binary(context, program).absolutePath) + command.arguments)
                .directory(workDir)
                .redirectErrorStream(true)
            builder.environment().apply {
                putAll(command.environment)
                AetherCoreManager.certificateDirectories(File::isDirectory)?.let { put(AetherCoreManager.CERT_DIR_ENV, it) }
                put("HOME", workDir.absolutePath)
                put("TMPDIR", context.cacheDir.absolutePath)
            }
            helper = Running(key, program, remarks, builder.start(), files)
            // Nothing is typed to a helper. MasterDNS waits for Enter after a failed start, and would never end.
            try {
                helper.process.outputStream.close()
            } catch (_: Exception) {
                // closed already
            }
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "$TAG: failed to launch the ${program.label} helper", e)
            files.forEach { deleteQuietly(it) }
            return TunnelHelper.notStartedMessage(program, e.message ?: e.javaClass.simpleName)
        }
        synchronized(lock) { running.add(helper) }
        watch(helper, onExit)

        for (look in 0 until LISTEN_LOOKS) {
            if (!isAlive(helper.process)) {
                // Its last words are read by another thread; they get a moment to arrive.
                awaitUntil(300L) { helper.lastLine != null }
                helper.stopping = true
                return TunnelHelper.stoppedAtOnceMessage(program, remarks, helper.lastLine)
            }
            if (generation != startedAt) return null
            if (isListening(command.listenPort)) return null
            sleep(LISTEN_POLL_MS)
        }
        LogUtil.i(AppConfig.TAG, "$TAG: ${TunnelHelper.stillLookingMessage(program)}")
        return null
    }

    /** Relays what [helper] says to the app's log, and tells [onExit] when it ends without having been stopped. */
    private fun watch(helper: Running, onExit: (String) -> Unit) {
        val thread = Thread({
            try {
                helper.process.inputStream.bufferedReader().forEachLine { line ->
                    if (line.isNotBlank()) {
                        helper.lastLine = line
                        LogUtil.i(AppConfig.TAG, "$TAG: [${helper.program.label}] $line")
                    }
                }
            } catch (e: Exception) {
                LogUtil.d(AppConfig.TAG, "$TAG: ${helper.program.label} output closed: ${e.message}")
            }
            val exitCode = try {
                helper.process.waitFor()
            } catch (_: InterruptedException) {
                -1
            }
            val byItself = !helper.stopping
            val wasListed = synchronized(lock) { running.remove(helper) }
            if (byItself) {
                LogUtil.e(AppConfig.TAG, "$TAG: the ${helper.program.label} helper of \"${helper.remarks}\" exited on its own with code $exitCode")
                helper.files.forEach { deleteQuietly(it) }
                // A helper that ends while its start still waits for it is told by that start.
                if (wasListed && !helper.stopping) {
                    onExit(TunnelHelper.stoppedWhileConnectedMessage(helper.program, helper.remarks, helper.lastLine))
                }
            }
        }, "tunnel-helper-${helper.program.label}")
        thread.isDaemon = true
        thread.start()
    }

    /** The text of the file MasterDNS ships in the app's assets whose name has [ending] in it; "" when it ships none. */
    private fun shippedText(context: Context, ending: String): String = try {
        val name = shippedNames(context)
            .filter { it.contains(ending, ignoreCase = true) }
            .sortedByDescending { it.contains("client", ignoreCase = true) }
            .firstOrNull()
        if (name == null) "" else context.assets.open(name).bufferedReader().use { it.readText() }
    } catch (e: Exception) {
        LogUtil.w(AppConfig.TAG, "$TAG: the settings MasterDNS ships could not be read", e)
        ""
    }

    /** The resolver list MasterDNS ships in the app's assets, copied to where its client can read it; null when it ships none. */
    private fun shippedResolversFile(context: Context, workDir: File, id: String): File? = try {
        val name = shippedNames(context).firstOrNull { it.contains("resolver", ignoreCase = true) }
        if (name == null) {
            null
        } else {
            val text = context.assets.open(name).bufferedReader().use { it.readText() }
            File(workDir, "masterdns_${id}_shipped_resolvers.txt").also { writePrivate(it, text) }
        }
    } catch (e: Exception) {
        LogUtil.w(AppConfig.TAG, "$TAG: the resolver list MasterDNS ships could not be read", e)
        null
    }

    /** The files of the app's assets that are MasterDNS's: those in the folder "masterdns", and those named after it. */
    private fun shippedNames(context: Context): List<String> {
        val inFolder = context.assets.list(TunnelHelper.MASTER_DNS).orEmpty().map { "${TunnelHelper.MASTER_DNS}/$it" }
        val named = context.assets.list("").orEmpty().filter { it.contains(TunnelHelper.MASTER_DNS, ignoreCase = true) && it.contains('.') }
        return inFolder + named
    }

    /** Writes [text] to [file], which only this app may read: it holds a key. */
    private fun writePrivate(file: File, text: String) {
        file.parentFile?.mkdirs()
        if (file.exists()) file.delete()
        file.createNewFile()
        file.setReadable(false, false)
        file.setWritable(false, false)
        file.setExecutable(false, false)
        file.setReadable(true, true)
        file.setWritable(true, true)
        file.writeText(text)
    }

    private fun deleteQuietly(file: File) {
        try {
            if (file.exists() && !file.delete()) {
                LogUtil.w(AppConfig.TAG, "$TAG: a file of a helper could not be deleted")
            }
        } catch (e: Exception) {
            LogUtil.w(AppConfig.TAG, "$TAG: a file of a helper could not be deleted", e)
        }
    }

    private fun isListening(port: Int): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(TunnelHelper.LOOPBACK, port), CONNECT_TIMEOUT_MS) }
        true
    } catch (_: Exception) {
        false
    }

    private fun isAlive(process: Process): Boolean = try {
        process.exitValue()
        false
    } catch (_: IllegalThreadStateException) {
        true
    }

    private fun awaitUntil(timeoutMs: Long, done: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            if (done()) return true
            if (System.currentTimeMillis() >= deadline) return false
            sleep(EXIT_POLL_MS)
        }
    }

    private fun sleep(millis: Long) {
        try {
            Thread.sleep(millis)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}
