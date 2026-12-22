package dev.kihi.phonegate.data.mcp

import dev.kihi.phonegate.data.phone.ApkStore
import dev.kihi.phonegate.domain.ApkSummary
import dev.kihi.phonegate.domain.AppIdentity
import dev.kihi.phonegate.domain.GateUrl
import dev.kihi.phonegate.domain.ReleaseUrl
import dev.kihi.phonegate.domain.ShellBackend
import dev.kihi.phonegate.domain.ShellQuote.quote
import dev.kihi.phonegate.domain.TailnetAddressSource
import java.io.File
import java.io.IOException
import javax.inject.Inject
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Reads an APK without installing it. Null when the file is not a valid APK. */
fun interface ApkReader {
    fun read(file: File): ApkSummary?
}

/** Fetches a release APK. Throws an IOException when it cannot. */
fun interface ApkDownloader {
    suspend fun download(url: String): File
}

class AppTools @Inject constructor(
    private val shell: ShellBackend,
    private val app: AppIdentity,
    private val store: ApkStore,
    private val reader: ApkReader,
    private val downloader: ApkDownloader,
    private val tailnet: TailnetAddressSource,
) {
    private val appField = text("package", "The app's id, such as com.example.app.")

    val tools = listOf(
        Tool(
            "list_apps", "List apps", "Lists installed apps by id.",
            listOf(flag("include_system", "Also list the apps that came with the phone.")),
            readOnly = true,
        ) { args ->
            val command = "pm list packages --show-versioncode" + if (args.flag("include_system")) "" else " -3"
            Plan(command) { words(clip(shell.output(command).lines().map { it.removePrefix("package:") }.sorted().joinToString("\n"))) }
        },
        Tool(
            "app_info", "App details", "An app's version, install dates and granted permissions.",
            listOf(appField),
            readOnly = true,
        ) { args ->
            val target = args.app()
            Plan("dumpsys package $target") { words(appInfo(target)) }
        },
        Tool("launch_app", "Open an app", "Opens an app like tapping its icon.", listOf(appField)) { args ->
            val target = args.app()
            Plan("Open $target") { words(launch(target)) }
        },
        Tool(
            "install_apk", "Install an app",
            "Installs or updates an app from an APK. Give the URL of an APK on a public GitHub release, or call it " +
                "with only a reason to get a link for uploading a file from the computer.",
            listOf(
                text("url", "https://github.com/OWNER/REPO/releases/download/TAG/FILE.apk", required = false),
                text("upload_id", "The id you got for a file you uploaded.", required = false),
            ),
        ) { args -> planInstall(args.optionalText("url"), args.optionalText("upload_id")) },
        change("uninstall_app", "Uninstall an app", "Removes an app and its data.") { "pm uninstall $it" },
        change("force_stop", "Force stop an app", "Stops an app and everything it is doing.") { "am force-stop $it" },
        change("clear_app_data", "Clear an app's data", "Deletes everything an app has saved, as if newly installed.") { "pm clear $it" },
    )

    private fun change(name: String, title: String, description: String, command: (String) -> String) =
        Tool(name, title, description, listOf(appField)) { args ->
            val target = args.app()
            if (target == app.packageName) throw BadInput("Phone Gate cannot do this to itself. The owner can do it in Settings.")
            val line = command(target)
            Plan(line) { words(shell.output(line, 60.seconds).ifEmpty { "Done." }) }
        }

    private suspend fun appInfo(target: String): String {
        val lines = shell.output("dumpsys package $target").lines().map { it.trim() }
        if (lines.none { it.startsWith("Package [$target]") }) throw IOException("$target is not installed.")
        return lines.filter { line -> INFO.any { line.startsWith(it) } || line.contains("granted=true") }
            .distinct().joinToString("\n").let { clip(it) }
    }

    private suspend fun launch(target: String): String {
        val found = shell.output("cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER $target")
        val screen = found.lines().map { it.trim() }.firstOrNull { it.startsWith("$target/") && ' ' !in it }
            ?: throw IOException("$target is not installed, or it has no icon to open.")
        val result = shell.output("am start -n ${quote(screen)}")
        if ("Error" in result) throw IOException(result)
        return "Opened $screen."
    }

    private suspend fun planInstall(url: String?, uploadId: String?): Plan {
        if (url != null && uploadId != null) throw BadInput("Give either url or upload_id, not both.")
        val (file, source) = when {
            url != null -> {
                if (!ReleaseUrl.isRelease(url)) {
                    throw BadInput("The URL has to be an APK on a public GitHub release. For anything else, download it and upload the file.")
                }
                downloader.download(url) to url
            }
            uploadId != null -> {
                val file = store.find(uploadId) ?: throw BadInput("There is no uploaded file with that id. Call install_apk again for a new link.")
                file to "a file sent from your computer"
            }
            else -> throw BadInput(uploadHelp())
        }
        val summary = reader.read(file) ?: throw IOException("That file is not a valid APK.")
        return Plan(summary.describe(source)) {
            // The same private copy the owner was told about is what gets installed.
            val result = file.inputStream().use { input ->
                shell.execRaw("cmd package install -r -t -S ${file.length()}", 4.minutes, input)
            }
            val output = result.bytes.decodeToString().trim()
            if (!result.succeeded || "Success" !in output) throw IOException("It was not installed. ${clip(output, 2_000)}")
            words("Installed ${summary.packageName} ${summary.version}.")
        }
    }

    private fun uploadHelp(): String {
        val address = tailnet.current() ?: throw IOException("Tailscale is not connected on the phone.")
        val id = store.newUploadId()
        return "To install a file from the computer, upload it first:\n" +
            "curl -fsS -T app.apk ${GateUrl.base(address)}/upload/$id\n" +
            "Then call install_apk again with upload_id \"$id\". The link works once, within 5 minutes."
    }

    private companion object {
        val INFO = listOf("versionName=", "versionCode=", "firstInstallTime=", "lastUpdateTime=", "installerPackageName=", "pkgFlags=")
    }
}
