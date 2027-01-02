package com.subcolab.android

import com.subcolab.android.colab.ColabClient
import com.subcolab.android.colab.ColabConnectionLostException
import com.subcolab.android.colab.ColabFatalKernelCrashException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class V315SubprocessIsolationAndUploadSkipTest {

    private fun locateWorkerScript(): File {
        return listOf(
            File("src/main/assets/audiobook_sync_worker.py"),
            File("app/src/main/assets/audiobook_sync_worker.py"),
        ).firstOrNull { it.isFile }
            ?: error("Could not locate audiobook_sync_worker.py from ${File(".").absolutePath}")
    }

    @Test
    fun driverIsolatesStagesUsesBaseForIntroAndLogsRamAndSignals() {
        val script = locateWorkerScript().readText(Charsets.UTF_8)

        // Driver runs heavy stages in isolated subprocesses
        assertTrue("Driver must spawn isolated subprocesses", script.contains("subprocess.Popen("))
        assertTrue("Driver must write separate stage scripts", script.contains("def write_stage_scripts("))
        assertTrue("Driver must read /proc/meminfo for RAM telemetry", script.contains("/proc/meminfo") && script.contains("MemAvailable"))
        assertTrue("Driver must log CUDA VRAM allocated/reserved MB", script.contains("memory_allocated()") && script.contains("memory_reserved()"))
        assertTrue("Driver must explain -9 SIGKILL / OOM exit", script.contains("SIGKILL") && script.contains("OOM"))
        assertTrue("Driver must explain -11 SIGSEGV exit", script.contains("SIGSEGV"))
        assertTrue("Driver must tee worker output and report returncode", script.contains("rc={returncode}"))

        // Stage A intro probe uses lightweight "base", NOT "turbo"
        val stageAMatch = Regex("""STAGE_A_INTRO_PROBE_SCRIPT = r'''([\s\S]*?)'''""").find(script)
        assertTrue("STAGE_A_INTRO_PROBE_SCRIPT must exist", stageAMatch != null)
        val stageASrc = stageAMatch!!.groupValues[1]
        assertTrue("Stage A must load whisper base", stageASrc.contains("whisper.load_model(\"base\""))
        assertFalse("Stage A must NOT load whisper turbo", stageASrc.contains("whisper.load_model(\"turbo\""))

        // Stage B MMS_FA keeps windows <= 30s and bounds Viterbi trellis
        val stageBMatch = Regex("""STAGE_B_MMS_ALIGN_SCRIPT = r'''([\s\S]*?)'''""").find(script)
        assertTrue("STAGE_B_MMS_ALIGN_SCRIPT must exist", stageBMatch != null)
        val stageBSrc = stageBMatch!!.groupValues[1]
        assertTrue("Stage B must cap windows at <= 30s", stageBSrc.contains("WINDOW_SECONDS = 30.0") && stageBSrc.contains("min(WINDOW_SECONDS, 30.0)"))
        assertTrue("Stage B must bound forced_align trellis cells", stageBSrc.contains("MAX_TRELLIS_CELLS"))
        assertTrue("Stage B must use torch.inference_mode()", stageBSrc.contains("torch.inference_mode()"))
        assertTrue("Stage B must stream slices with ffmpeg start_seconds", stageBSrc.contains("start_seconds=cur_sec"))

        // Stage C uses whisper turbo alone
        val stageCMatch = Regex("""STAGE_C_WHISPER_TURBO_SCRIPT = r'''([\s\S]*?)'''""").find(script)
        assertTrue("STAGE_C_WHISPER_TURBO_SCRIPT must exist", stageCMatch != null)
        val stageCSrc = stageCMatch!!.groupValues[1]
        assertTrue("Stage C must load whisper turbo", stageCSrc.contains("whisper.load_model(\"turbo\""))

        // Banned imports/APIs across driver + all embedded workers
        assertFalse("Must not reference faster_whisper", Regex("""\bfaster_whisper\b""").containsMatchIn(script))
        assertFalse("Must not reference faster-whisper", script.contains("faster-whisper"))
        assertFalse("Must not reference stable-ts", script.contains("stable-ts"))
        assertFalse("Must not reference stable_whisper", Regex("""\bstable_whisper\b""").containsMatchIn(script))
        assertFalse("Must not call PyAV av.open", Regex("""\bav\.open\s*\(""").containsMatchIn(script))
        assertFalse("Must not call torchaudio.load", Regex("""\btorchaudio\.load\s*\(""").containsMatchIn(script))
    }

    @Test
    fun allGeneratedPythonScriptsPassPyCompileWhenPython3Available() {
        val worker = locateWorkerScript()
        val hasPython = runCatching {
            val p = ProcessBuilder("python3", "--version").redirectErrorStream(true).start()
            p.waitFor() == 0
        }.getOrDefault(false)
        if (!hasPython) return

        val tempDir = Files.createTempDirectory("subcolab_pycompile_v315_").toFile()
        try {
            val pyCode = """
                import importlib.util, os, py_compile, sys, tempfile
                driver_path, out_dir = sys.argv[1], sys.argv[2]
                spec = importlib.util.spec_from_file_location("driver_mod", driver_path)
                mod = importlib.util.module_from_spec(spec)
                spec.loader.exec_module(mod)
                scripts = mod.write_stage_scripts(out_dir)
                pyc_dir = os.path.join(out_dir, "_pyc")
                os.makedirs(pyc_dir, exist_ok=True)
                all_paths = [driver_path] + list(scripts.values())
                for p in all_paths:
                    cfile = os.path.join(pyc_dir, os.path.basename(p) + "c")
                    py_compile.compile(p, cfile=cfile, doraise=True)
                print(f"COMPILED={len(all_paths)}")
            """.trimIndent()
            val proc = ProcessBuilder(
                "python3",
                "-c",
                pyCode,
                worker.absolutePath,
                tempDir.absolutePath,
            ).apply {
                environment()["PYTHONDONTWRITEBYTECODE"] = "1"
            }.redirectErrorStream(true).start()
            val output = proc.inputStream.bufferedReader(Charsets.UTF_8).readText()
            val exitCode = proc.waitFor()
            assertEquals("py_compile failed on generated scripts:\n$output", 0, exitCode)
            assertTrue("Expected driver + 6 stage scripts compiled, got: $output", output.contains("COMPILED=7"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun uploadSkipMatchesExactByteSizeAndRejectsMissingOrChangedFiles() {
        val dirJson = """
            {
              "name": "subcolab_abook_abc",
              "path": "subcolab_abook_abc",
              "type": "directory",
              "content": [
                {"name": "part_0.opus", "type": "file", "size": 3456789},
                {"name": "part_1.opus", "type": "file", "size": 2000111},
                {"name": "attached.epub", "type": "file", "size": 512000},
                {"name": "subdir", "type": "directory", "size": null}
              ]
            }
        """.trimIndent()

        val sizes = ColabClient.parseDirectoryFileSizesFromContentsJson(dirJson)
        assertEquals(3, sizes.size)
        assertEquals(3456789L, sizes["part_0.opus"])
        assertEquals(512000L, sizes["attached.epub"])

        assertTrue(ColabClient.shouldSkipExistingUpload("part_0.opus", 3456789L, sizes))
        assertFalse(ColabClient.shouldSkipExistingUpload("part_0.opus", 3456790L, sizes))
        assertFalse(ColabClient.shouldSkipExistingUpload("part_2.opus", 12345L, sizes))
        assertFalse(ColabClient.shouldSkipExistingUpload("part_0.opus", 0L, sizes))
        assertTrue(ColabClient.parseDirectoryFileSizesFromContentsJson("not json").isEmpty())
    }

    @Test
    fun fatalKernelRestartOrSignalCrashNeverRetriesOrAllocatesSecondT4() {
        val fatalMessages = listOf(
            "Connection was lost: kernel entered restarting state",
            "Kernel crash: kernel entered dead state",
            "[STAGE_B_MMS_FA] exit=-9 (SIGKILL (likely Linux OOM killer))",
            "[STAGE_B_MMS_FA] exit=-11 (SIGSEGV (native segfault))",
            "returncode=-9",
            "returncode=-11",
        )
        for (msg in fatalMessages) {
            assertTrue("Expected fatal classification for: $msg", ColabClient.isFatalKernelOrWorkerFailureMessage(msg))
            val wrapped = ColabConnectionLostException(msg)
            assertFalse("Must NOT retry fatal error: $msg", ColabClient.shouldRetryOnSameVm(wrapped))
            assertFalse("Must NOT allocate 2nd T4 for fatal error: $msg", ColabClient.shouldAllocateReplacementVmOnRetry(wrapped))
        }

        val fatalEx = ColabFatalKernelCrashException("kernel entered restarting state")
        assertFalse(ColabClient.shouldRetryOnSameVm(fatalEx))
        assertFalse(ColabClient.shouldAllocateReplacementVmOnRetry(fatalEx))

        val transientBlip = ColabConnectionLostException("WebSocket closed: 1006 unexpected EOF")
        assertTrue("Transient network blip may retry once on SAME VM", ColabClient.shouldRetryOnSameVm(transientBlip))
        assertFalse("Even transient blip must NOT silently allocate a 2nd T4 GPU", ColabClient.shouldAllocateReplacementVmOnRetry(transientBlip))
    }
}
