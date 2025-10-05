package com.example.musicdownloaderapp

import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // 1. Inicializar la librería de descarga
        initializeDownload()

        // 2. Enlazar componentes
        val urlInput = findViewById<EditText>(R.id.url_input)
        val downloadButton = findViewById<Button>(R.id.download_button)
        val progressBar = findViewById<ProgressBar>(R.id.progress_bar)
        val statusText = findViewById<TextView>(R.id.status_text)

        // 3. Definir la acción del botón
        downloadButton.setOnClickListener {
            val url = urlInput.text.toString().trim()
            if (url.isNotEmpty()) {

                // Transición de interfaz: Ocultar botón, mostrar progreso
                downloadButton.visibility = View.GONE
                urlInput.visibility = View.GONE
                progressBar.visibility = View.VISIBLE
                statusText.visibility = View.VISIBLE
                statusText.text = "Iniciando descarga..."

                // Inicia el pipeline de descarga y conversión
                startDownloadPipeline(url, downloadButton, urlInput, progressBar, statusText)
            } else {
                Toast.makeText(this, "Por favor, ingresa una URL.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Inicializa el motor de yt-dlp. Debe hacerse solo una vez.
    private fun initializeDownload() {
        try {
            YoutubeDL.getInstance().init(this)
            Log.d("Downloader", "YoutubeDL inicializado correctamente.")
        } catch (e: YoutubeDLException) {
            Log.e("Downloader", "Fallo al inicializar youtubedl-android", e)
            Toast.makeText(this, "ERROR: Fallo al inicializar motor de descarga.", Toast.LENGTH_LONG).show()
        }
    }

    // -------------------------------------------------------------------
    // FLUJO DE DESCARGA MAESTRO (usa Coroutines)
    // -------------------------------------------------------------------

    private fun startDownloadPipeline(
        url: String,
        button: Button,
        input: EditText,
        progressBar: ProgressBar,
        statusText: TextView
    ) {
        // Usa lifecycleScope para lanzar la tarea y que se detenga si la actividad se destruye
        lifecycleScope.launch(Dispatchers.Main) {
            try {

                // --- FASE 1: DESCARGA REAL DE YOUTUBE (Se ejecuta en Dispatchers.IO) ---
                statusText.text = "1/2: Descargando audio de YouTube..."
                val inputPath = downloadAudioStream(url, statusText)

                // --- FASE 2: CONVERSIÓN FFmpeg (Se ejecuta en Dispatchers.IO) ---
                statusText.text = "2/2: Convirtiendo a MP3..."
                convertAudioToMp3(inputPath, statusText)

                // --- ÉXITO TOTAL ---
                Toast.makeText(this@MainActivity, "✅ ¡Descarga y Conversión Terminada!", Toast.LENGTH_LONG).show()
                statusText.text = "✅ FINALIZADO. MP3 guardado en la carpeta de la App."

            } catch (e: Exception) {
                // --- MANEJO DE ERRORES ---
                Log.e("Downloader", "Error en el pipeline de descarga: ${e.message}", e)
                Toast.makeText(this@MainActivity, "❌ ERROR: ${e.message}", Toast.LENGTH_LONG).show()
                statusText.text = "❌ ERROR: Descarga fallida. ${e.message}"
            } finally {
                // Restablecer la UI al finalizar o fallar
                restablecerUI(button, input, progressBar, statusText)
            }
        }
    }

    // Función suspendida para la descarga real de audio
    private suspend fun downloadAudioStream(
        videoUrl: String,
        statusText: TextView
    ): String = withContext(Dispatchers.IO) {
        val tempDir = this@MainActivity.getExternalFilesDir(null)
        val tempFileName = "temp_audio.m4a"
        val tempFile = File(tempDir, tempFileName)
        val tempFilePath = tempFile.absolutePath

        if (tempFile.exists()) tempFile.delete()

        val request = YoutubeDLRequest(videoUrl)

        // Opciones para extraer solo el mejor audio en formato m4a/mp4
        request.addOption("--extract-audio")
        request.addOption("--audio-format", "m4a")
        request.addOption("-o", tempFilePath)

        // Envolver la ejecución bloqueante en suspendCoroutine para Coroutines
        return@withContext suspendCoroutine { continuation ->
            YoutubeDL.getInstance().execute(
                request,
                { progress ->
                    // Actualiza el progreso en el hilo de la UI
                    runOnUiThread {
                        statusText.text = "Descargando... ${progress.toInt()}%"
                    }
                }
            ) { exitCode ->
                // Callback de finalización
                if (exitCode == 0) {
                    // Éxito: el archivo .m4a ya está descargado en tempFilePath
                    continuation.resume(tempFilePath)
                } else {
                    // Fallo
                    val errorMessage = "yt-dlp falló (código $exitCode). URL inválida o error interno."
                    continuation.resumeWithException(RuntimeException(errorMessage))
                }
            }
        }
    }

    // Función para la conversión usando FFmpegKit
    private suspend fun convertAudioToMp3(inputPath: String, statusText: TextView) {
        val outputPath = inputPath.replace(".m4a", "_final.mp3")
        val inputFile = File(inputPath)

        // Borrar archivo de salida anterior
        File(outputPath).delete()

        val comandoFFmpeg = "-i $inputPath -acodec libmp3lame $outputPath"

        return suspendCoroutine { continuation ->
            FFmpegKit.executeAsync(
                comandoFFmpeg,
                { session ->
                    val returnCode = session.returnCode

                    if (ReturnCode.isSuccess(returnCode)) {
                        // Limpieza: Borrar archivo .m4a intermedio
                        inputFile.delete()
                        continuation.resume(Unit)
                    } else {
                        val log = session.allLogsAsString
                        continuation.resumeWithException(RuntimeException("Error FFmpeg: $log"))
                    }
                },
                null, // Log Callback
                { execution ->
                    // Callback de progreso de FFmpegKit
                    runOnUiThread {
                        statusText.text = "Convirtiendo... ${execution.time / 1000}s"
                    }
                }
            )
        }
    }

    // Función para restablecer la interfaz de usuario
    private fun restablecerUI(button: Button, input: EditText, progressBar: ProgressBar, statusText: TextView) {
        progressBar.visibility = View.GONE
        button.visibility = View.VISIBLE
        input.visibility = View.VISIBLE
    }
}
