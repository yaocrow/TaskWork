package com.taskwork.phone.stream

import android.util.Log
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets

/**
 * Local-only MJPEG-ish viewer for the screen stream.
 *
 * The socket binds to 127.0.0.1, so it is reachable from the emulator itself and
 * through `adb forward tcp:8765 tcp:8765` on the host. It is intentionally not
 * exposed on the LAN: a live screen feed is sensitive and P2.0 has no auth layer.
 */
class ScreenStreamServer(
    private val port: Int = DEFAULT_PORT
) {

    @Volatile
    private var running = false

    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null

    fun start() {
        if (running) return
        running = true
        acceptThread = Thread({ acceptLoop() }, "TaskWorkScreenViewer").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptThread?.interrupt()
        acceptThread = null
    }

    private fun acceptLoop() {
        try {
            val socket = ServerSocket(
                port,
                32,
                InetAddress.getByName("127.0.0.1")
            )
            serverSocket = socket
            ScreenStreamBus.markServerReady()
            while (running) {
                val client = try {
                    socket.accept()
                } catch (_: IOException) {
                    break
                }
                Thread({ handleClient(client) }, "TaskWorkScreenViewerClient").apply {
                    isDaemon = true
                    start()
                }
            }
        } catch (error: IOException) {
            ScreenStreamBus.serverFail(
                "本机查看服务未启动：${error.message ?: "端口被占用"}"
            )
            Log.w(TAG, "screen viewer failed", error)
        } finally {
            runCatching { serverSocket?.close() }
            serverSocket = null
        }
    }

    private fun handleClient(client: Socket) {
        try {
            client.use {
                it.soTimeout = 5_000
                val reader = BufferedReader(
                    InputStreamReader(
                        BufferedInputStream(it.getInputStream()),
                        StandardCharsets.US_ASCII
                    )
                )
                val requestLine = reader.readLine() ?: return
                // Drain headers. The viewer only needs the path.
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                }
                val path = requestLine.split(' ')
                    .getOrNull(1)
                    ?.substringBefore('?')
                    ?: "/"
                val output = BufferedOutputStream(it.getOutputStream())

                when {
                    path == "/" || path == "/index.html" -> {
                        sendBytes(output, "text/html; charset=utf-8", VIEWER_HTML.toByteArray(StandardCharsets.UTF_8))
                    }

                    path == "/frame.jpg" -> {
                        val jpeg = ScreenStreamBus.latestJpeg.value
                        if (jpeg == null) {
                            sendText(output, 503, "Waiting for the first screen frame")
                        } else {
                            sendBytes(output, "image/jpeg", jpeg)
                        }
                    }

                    path == "/status" -> {
                        val json = """{"fps":${ScreenStreamBus.fps.value},"running":${ScreenStreamBus.running.value}}"""
                        sendBytes(output, "application/json; charset=utf-8", json.toByteArray(StandardCharsets.UTF_8))
                    }

                    else -> sendText(output, 404, "Not found")
                }
                output.flush()
            }
        } catch (error: IOException) {
            Log.d(TAG, "viewer client closed: ${error.message}")
        }
    }

    private fun sendBytes(output: BufferedOutputStream, contentType: String, body: ByteArray) {
        val headers = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: $contentType\r\n" +
            "Cache-Control: no-store, no-cache, must-revalidate\r\n" +
            "Pragma: no-cache\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Connection: close\r\n\r\n"
        output.write(headers.toByteArray(StandardCharsets.US_ASCII))
        output.write(body)
    }

    private fun sendText(output: BufferedOutputStream, status: Int, message: String) {
        val body = message.toByteArray(StandardCharsets.UTF_8)
        val reason = if (status == 503) "Service Unavailable" else "Not Found"
        val headers = "HTTP/1.1 $status $reason\r\n" +
            "Content-Type: text/plain; charset=utf-8\r\n" +
            "Cache-Control: no-store\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Connection: close\r\n\r\n"
        output.write(headers.toByteArray(StandardCharsets.US_ASCII))
        output.write(body)
    }

    companion object {
        const val DEFAULT_PORT = 8765
        private const val TAG = "TaskWorkScreenViewer"

        private val VIEWER_HTML = """
            <!doctype html>
            <html lang="zh-CN">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1">
              <title>TaskWork 实时屏幕</title>
              <style>
                :root { color-scheme: dark; }
                * { box-sizing: border-box; }
                body {
                  margin: 0; min-height: 100vh; display: grid; place-items: center;
                  background: radial-gradient(circle at 20% 10%, #243447 0, #10151d 45%, #090b0f 100%);
                  color: #eaf0f7; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", "PingFang SC", sans-serif;
                }
                .phone {
                  width: min(92vw, 460px); padding: 18px; border-radius: 26px;
                  background: #0b0e13; border: 1px solid rgba(255,255,255,.12);
                  box-shadow: 0 24px 80px rgba(0,0,0,.55);
                }
                .bar { display: flex; align-items: center; gap: 10px; margin-bottom: 12px; }
                .dot { width: 9px; height: 9px; border-radius: 50%; background: #41d69a; box-shadow: 0 0 12px #41d69a; }
                .dot.idle { background: #ff7b72; box-shadow: 0 0 12px #ff7b72; }
                .title { font-size: 15px; font-weight: 650; letter-spacing: .02em; }
                .meta { margin-left: auto; font-size: 11px; color: #8c9aab; font-variant-numeric: tabular-nums; }
                .screen {
                  width: 100%; aspect-ratio: 9 / 16; object-fit: contain; border-radius: 16px;
                  background: #000; display: block;
                }
                .hint { margin-top: 10px; font-size: 11px; line-height: 1.6; color: #8c9aab; }
                .hint code { color: #b9c8db; background: rgba(255,255,255,.06); padding: 1px 5px; border-radius: 5px; }
                .empty { color: #8c9aab; font-size: 12px; }
              </style>
            </head>
            <body>
              <div class="phone">
                <div class="bar">
                  <span class="dot" id="dot"></span>
                  <span class="title">TaskWork 实时屏幕</span>
                  <span class="meta" id="meta">连接中</span>
                </div>
                <img class="screen" id="screen" alt="实时屏幕" />
                <div class="hint">
                  仅在本机回环地址提供画面。电脑端先执行 <code>adb forward tcp:8765 tcp:8765</code>，
                  再打开 <code>http://127.0.0.1:8765</code>。
                </div>
              </div>
              <script>
                const img = document.getElementById('screen');
                const dot = document.getElementById('dot');
                const meta = document.getElementById('meta');
                let failures = 0;
                function next() {
                  const started = performance.now();
                  img.onload = () => {
                    failures = 0;
                    dot.classList.remove('idle');
                    meta.textContent = `${'$'}{Math.round(performance.now() - started)} ms`;
                    setTimeout(next, 200);
                  };
                  img.onerror = () => {
                    failures += 1;
                    if (failures > 3) {
                      dot.classList.add('idle');
                      meta.textContent = '等待画面';
                    }
                    setTimeout(next, 500);
                  };
                  img.src = '/frame.jpg?t=' + Date.now();
                }
                next();
                setInterval(async () => {
                  try {
                    const r = await fetch('/status', { cache: 'no-store' });
                    const s = await r.json();
                    if (s.running) dot.classList.remove('idle');
                    else dot.classList.add('idle');
                  } catch (_) {}
                }, 1500);
              </script>
            </body>
            </html>
        """.trimIndent()
    }
}
