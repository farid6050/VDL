package com.example.vdl

import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.View
import android.webkit.MimeTypeMap
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.vdl.databinding.ActivityMainBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.tabs.TabLayout
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private lateinit var historyStore: HistoryStore
    private val historyItems = mutableListOf<DownloadHistoryItem>()
    private lateinit var historyAdapter: HistoryAdapter

    @Volatile
    private var engineReady = false
    @Volatile
    private var isDownloading = false
    private var activeProcessId: String? = null
    private var downloadJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        applySavedTheme()
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        historyStore = HistoryStore(this)
        historyItems.addAll(historyStore.loadAll())

        setupTabs()
        setupHistoryList()
        setupControls()
        initEngine()
        handleShareIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
        uiScope.cancel()
    }

    private fun applySavedTheme() {
        val prefs = getSharedPreferences("vdl_prefs", Context.MODE_PRIVATE)
        val mode = prefs.getInt("night_mode", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        AppCompatDelegate.setDefaultNightMode(mode)
    }

    private fun setupTabs() {
        updateHistoryTabTitle()
        binding.tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                val isHistory = tab.position == 1
                binding.downloaderPage.visibility = if (isHistory) View.GONE else View.VISIBLE
                binding.historyPage.visibility = if (isHistory) View.VISIBLE else View.GONE
            }

            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
    }

    private fun setupHistoryList() {
        historyAdapter = HistoryAdapter(
            items = historyItems,
            onOpen = { openHistoryItem(it) },
            onShare = { shareHistoryItem(it) },
            onRemove = { removeHistoryItem(it) }
        )
        binding.rvHistory.layoutManager = LinearLayoutManager(this)
        binding.rvHistory.adapter = historyAdapter
        refreshHistoryEmptyState()
    }

    private fun setupControls() {
        binding.btnToggleTheme.setOnClickListener {
            val prefs = getSharedPreferences("vdl_prefs", Context.MODE_PRIVATE)
            val currentNight = (resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
            val nextMode = if (currentNight) {
                AppCompatDelegate.MODE_NIGHT_NO
            } else {
                AppCompatDelegate.MODE_NIGHT_YES
            }
            prefs.edit().putInt("night_mode", nextMode).apply()
            AppCompatDelegate.setDefaultNightMode(nextMode)
        }

        binding.btnUpdateEngine.setOnClickListener { updateEngine() }

        binding.btnPaste.setOnClickListener { pasteFromClipboard() }

        binding.btnFetchInfo.setOnClickListener { fetchVideoInfo() }

        binding.toggleFormatMode.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val audioMode = checkedId == R.id.btnModeAudio
            binding.scrollVideoQuality.visibility = if (audioMode) View.GONE else View.VISIBLE
            binding.scrollAudioQuality.visibility = if (audioMode) View.VISIBLE else View.GONE
            binding.switchSubtitles.visibility = if (audioMode) View.INVISIBLE else View.VISIBLE
        }

        binding.btnDownload.setOnClickListener { startDownload() }

        binding.btnCancel.setOnClickListener { cancelActiveDownload() }

        binding.btnClearHistory.setOnClickListener {
            if (historyItems.isEmpty()) return@setOnClickListener
            MaterialAlertDialogBuilder(this)
                .setTitle("ইতিহাস মুছবেন?")
                .setMessage("ডাউনলোড তালিকা থেকে সব আইটেম সরানো হবে (ফোনের ফাইল মুছবে না)।")
                .setNegativeButton("না", null)
                .setPositiveButton("হ্যাঁ, মুছুন") { _, _ ->
                    historyItems.clear()
                    historyStore.saveAll(historyItems)
                    historyAdapter.notifyDataSetChanged()
                    refreshHistoryEmptyState()
                    updateHistoryTabTitle()
                }
                .show()
        }
    }

    private fun initEngine() {
        binding.tvEngineStatus.text = "ইঞ্জিন প্রস্তুত হচ্ছে..."
        uiScope.launch {
            val error = withContext(Dispatchers.IO) {
                try {
                    YoutubeDL.getInstance().init(application)
                    FFmpeg.getInstance().init(application)
                    null
                } catch (e: Exception) {
                    e.message ?: "Unknown error"
                }
            }
            if (error == null) {
                engineReady = true
                binding.tvEngineStatus.text = "ইঞ্জিন প্রস্তুত ✓"
                binding.tvEngineStatus.setTextColor(
                    ContextCompat.getColor(this@MainActivity, R.color.vdl_success)
                )
            } else {
                binding.tvEngineStatus.text = "ইঞ্জিন ত্রুটি: $error"
                binding.tvEngineStatus.setTextColor(
                    ContextCompat.getColor(this@MainActivity, R.color.vdl_error)
                )
            }
        }
    }

    private fun updateEngine() {
        if (!engineReady) {
            showToast("ইঞ্জিন এখনো প্রস্তুত হচ্ছে, একটু অপেক্ষা করুন")
            return
        }
        binding.btnUpdateEngine.isEnabled = false
        binding.tvEngineStatus.text = "yt-dlp আপডেট হচ্ছে..."
        uiScope.launch {
            val resultText = withContext(Dispatchers.IO) {
                try {
                    when (YoutubeDL.getInstance().updateYoutubeDL(application, YoutubeDL.UpdateChannel.STABLE)) {
                        YoutubeDL.UpdateStatus.DONE -> "ইঞ্জিন আপডেট সম্পন্ন ✓"
                        YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "ইঞ্জিন আগে থেকেই আপ-টু-ডেট ✓"
                        else -> "আপডেট যাচাই সম্পন্ন"
                    }
                } catch (e: Exception) {
                    "আপডেট ব্যর্থ: ${e.message}"
                }
            }
            binding.tvEngineStatus.text = resultText
            binding.btnUpdateEngine.isEnabled = true
            showToast(resultText)
        }
    }

    private fun pasteFromClipboard() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip
        val raw = clip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim().orEmpty()
        if (raw.isEmpty()) {
            showToast("ক্লিপবোর্ডে কোনো লিংক পাওয়া যায়নি")
            return
        }
        val url = extractUrl(raw)
        binding.etUrl.setText(url)
        binding.etUrl.setSelection(url.length)
        if (engineReady && url.startsWith("http")) {
            fetchVideoInfo()
        }
    }

    private fun handleShareIntent(i: Intent?) {
        if (i?.action != Intent.ACTION_SEND) return
        val text = i.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val url = extractUrl(text)
        binding.etUrl.setText(url)
        binding.etUrl.setSelection(url.length)
        binding.tabLayout.getTabAt(0)?.select()
    }

    private fun extractUrl(text: String): String {
        return Regex("https?://\\S+").find(text)?.value ?: text.trim()
    }

    private fun fetchVideoInfo() {
        val url = binding.etUrl.text?.toString()?.trim().orEmpty()
        if (!engineReady) {
            showToast("ইঞ্জিন প্রস্তুত হচ্ছে, একটু অপেক্ষা করুন")
            return
        }
        if (url.isEmpty()) {
            showToast("আগে একটি লিংক দিন")
            return
        }

        binding.btnFetchInfo.isEnabled = false
        binding.tvStatusDetail.text = "ভিডিওর তথ্য আনা হচ্ছে..."

        uiScope.launch {
            val infoResult = withContext(Dispatchers.IO) {
                try {
                    val info = YoutubeDL.getInstance().getInfo(url)
                    val thumbBitmap = info.thumbnail?.let { loadBitmap(it) }
                    Result.success(Pair(info, thumbBitmap))
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }

            binding.btnFetchInfo.isEnabled = true
            infoResult.onSuccess { (info, bitmap) ->
                binding.cardPreview.visibility = View.VISIBLE
                binding.tvVideoTitle.text = info.title ?: "শিরোনাম পাওয়া যায়নি"
                val uploader = info.uploader?.takeIf { it.isNotBlank() } ?: "Unknown"
                val ext = info.ext?.uppercase(Locale.getDefault()) ?: "MEDIA"
                binding.tvVideoMeta.text = "$uploader • $ext"
                binding.tvDuration.text = formatDuration(info.duration)
                binding.tvDuration.visibility = if (info.duration > 0) View.VISIBLE else View.GONE
                if (bitmap != null) {
                    binding.ivThumbnail.setImageBitmap(bitmap)
                } else {
                    binding.ivThumbnail.setImageResource(R.drawable.bg_hero_gradient)
                }
                binding.tvStatusDetail.text = "তথ্য পাওয়া গেছে! এবার ডাউনলোড শুরু করতে পারেন।"
            }.onFailure { err ->
                binding.cardPreview.visibility = View.GONE
                binding.tvStatusDetail.text = "তথ্য আনতে সমস্যা: ${err.message}"
            }
        }
    }

    private fun loadBitmap(urlString: String): Bitmap? {
        return try {
            val conn = URL(urlString).openConnection() as HttpURLConnection
            conn.connectTimeout = 7000
            conn.readTimeout = 7000
            conn.inputStream.use { BitmapFactory.decodeStream(it) }
        } catch (_: Exception) {
            null
        }
    }

    private fun formatDuration(seconds: Int): String {
        if (seconds <= 0) return ""
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%02d:%02d", m, s)
        }
    }

    private fun startDownload() {
        val url = binding.etUrl.text?.toString()?.trim().orEmpty()
        if (!engineReady) {
            showToast("একটু অপেক্ষা করুন, ইঞ্জিন প্রস্তুত হচ্ছে...")
            return
        }
        if (url.isEmpty()) {
            showToast("আগে ভিডিও বা অডিও লিংক দিন")
            return
        }
        if (isDownloading) {
            showToast("একটি ডাউনলোড ইতিমধ্যে চলছে")
            return
        }

        val audioMode = binding.toggleFormatMode.checkedButtonId == R.id.btnModeAudio
        val qualityLabel = getSelectedQualityLabel(audioMode)
        val processId = "vdl_${System.currentTimeMillis()}"
        activeProcessId = processId
        isDownloading = true
        setDownloadingUi(true)

        binding.progressBar.progress = 0
        binding.tvPercent.text = "0%"
        binding.tvStatusTitle.text = if (audioMode) "অডিও ডাউনলোড হচ্ছে ($qualityLabel)" else "ভিডিও ডাউনলোড হচ্ছে ($qualityLabel)"
        binding.tvStatusDetail.text = "সংযোগ করা হচ্ছে..."

        downloadJob = uiScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                val tmpDir = File(getExternalFilesDir(null), "t_${System.currentTimeMillis()}").apply { mkdirs() }
                try {
                    val req = YoutubeDLRequest(url)
                    req.addOption("-o", "${tmpDir.absolutePath}/%(title).80s.%(ext)s")
                    if (binding.switchPlaylist.isChecked) {
                        req.addOption("--yes-playlist")
                    } else {
                        req.addOption("--no-playlist")
                    }

                    if (audioMode) {
                        req.addOption("-x")
                        when (binding.chipGroupAudioQuality.checkedChipId) {
                            R.id.chipMp3Med -> {
                                req.addOption("--audio-format", "mp3")
                                req.addOption("--audio-quality", "5")
                            }
                            R.id.chipM4a -> {
                                req.addOption("--audio-format", "m4a")
                            }
                            else -> {
                                req.addOption("--audio-format", "mp3")
                                req.addOption("--audio-quality", "0")
                            }
                        }
                    } else {
                        val formatSelector = when (binding.chipGroupVideoQuality.checkedChipId) {
                            R.id.chip1080 -> "bv*[height<=1080][ext=mp4]+ba[ext=m4a]/b[height<=1080][ext=mp4]/bv*[height<=1080]+ba/b[height<=1080]"
                            R.id.chip720 -> "bv*[height<=720][ext=mp4]+ba[ext=m4a]/b[height<=720][ext=mp4]/bv*[height<=720]+ba/b[height<=720]"
                            R.id.chip480 -> "bv*[height<=480][ext=mp4]+ba[ext=m4a]/b[height<=480][ext=mp4]/bv*[height<=480]+ba/b[height<=480]"
                            R.id.chip360 -> "bv*[height<=360][ext=mp4]+ba[ext=m4a]/b[height<=360][ext=mp4]/bv*[height<=360]+ba/b[height<=360]"
                            else -> "bv*[ext=mp4]+ba[ext=m4a]/b[ext=mp4]/bv*+ba/b"
                        }
                        req.addOption("-f", formatSelector)
                        req.addOption("--merge-output-format", "mp4")
                        if (binding.switchSubtitles.isChecked) {
                            req.addOption("--write-subs")
                            req.addOption("--write-auto-subs")
                            req.addOption("--sub-langs", "en.*,bn.*")
                            req.addOption("--embed-subs")
                        }
                    }

                    YoutubeDL.getInstance().execute(req, processId) { progress, etaInSeconds, line ->
                        val pct = progress.toInt().coerceIn(0, 100)
                        val etaText = if (etaInSeconds > 0) " • ETA ${etaInSeconds}s" else ""
                        val cleanLine = line.trim().take(90)
                        runOnUiThread {
                            binding.progressBar.progress = pct
                            binding.tvPercent.text = "$pct%"
                            if (cleanLine.isNotEmpty()) {
                                binding.tvStatusDetail.text = "$cleanLine$etaText"
                            }
                        }
                    }

                    val savedItems = mutableListOf<DownloadHistoryItem>()
                    tmpDir.listFiles()?.forEach { file ->
                        val name = file.name
                        if (!name.endsWith(".part") && !name.endsWith(".ytdl") && !name.endsWith(".vtt") && !name.endsWith(".srt")) {
                            val savedUri = saveToMediaStore(file)
                            if (savedUri != null) {
                                val mime = MimeTypeMap.getSingleton()
                                    .getMimeTypeFromExtension(file.extension.lowercase(Locale.US))
                                    ?: if (audioMode) "audio/mpeg" else "video/mp4"
                                savedItems.add(
                                    DownloadHistoryItem(
                                        id = UUID.randomUUID().toString(),
                                        title = file.nameWithoutExtension,
                                        formatLabel = qualityLabel,
                                        uriString = savedUri.toString(),
                                        mimeType = mime,
                                        sizeBytes = file.length(),
                                        timestamp = System.currentTimeMillis(),
                                        isAudio = audioMode
                                    )
                                )
                            }
                        }
                    }
                    Result.success(savedItems)
                } catch (e: Exception) {
                    Result.failure(e)
                } finally {
                    tmpDir.deleteRecursively()
                }
            }

            isDownloading = false
            activeProcessId = null
            setDownloadingUi(false)

            outcome.onSuccess { savedItems ->
                if (savedItems.isNotEmpty()) {
                    binding.progressBar.progress = 100
                    binding.tvPercent.text = "100%"
                    binding.tvStatusTitle.text = "ডাউনলোড সম্পন্ন ✓"
                    binding.tvStatusDetail.text = "${savedItems.size}টি ফাইল Downloads/VDL ফোল্ডারে সেভ হয়েছে।"

                    historyItems.addAll(0, savedItems)
                    historyStore.saveAll(historyItems)
                    historyAdapter.notifyDataSetChanged()
                    refreshHistoryEmptyState()
                    updateHistoryTabTitle()

                    val first = savedItems.first()
                    Snackbar.make(binding.root, "সেভ হয়েছে: ${first.title}", Snackbar.LENGTH_LONG)
                        .setAction("ওপেন") { openHistoryItem(first) }
                        .show()
                } else {
                    binding.tvStatusTitle.text = "ফাইল পাওয়া যায়নি"
                    binding.tvStatusDetail.text = "ডাউনলোড শেষে কোনো আউটপুট ফাইল তৈরি হয়নি।"
                }
            }.onFailure { err ->
                val msg = err.message.orEmpty()
                if (msg.contains("destroyed", ignoreCase = true) || msg.contains("interrupt", ignoreCase = true)) {
                    binding.tvStatusTitle.text = "ডাউনলোড বাতিল হয়েছে"
                    binding.tvStatusDetail.text = "ব্যবহারকারী ডাউনলোডটি বাতিল করেছেন।"
                } else {
                    binding.tvStatusTitle.text = "ডাউনলোড ব্যর্থ"
                    binding.tvStatusDetail.text = "ত্রুটি: $msg"
                }
            }
        }
    }

    private fun cancelActiveDownload() {
        val pid = activeProcessId ?: return
        binding.btnCancel.isEnabled = false
        binding.tvStatusDetail.text = "বাতিল করা হচ্ছে..."
        CoroutineScope(Dispatchers.IO).launch {
            try {
                YoutubeDL.getInstance().destroyProcessById(pid)
            } catch (_: Exception) {
            }
        }
    }

    private fun getSelectedQualityLabel(audioMode: Boolean): String {
        return if (audioMode) {
            when (binding.chipGroupAudioQuality.checkedChipId) {
                R.id.chipMp3Med -> "MP3 128k"
                R.id.chipM4a -> "M4A"
                else -> "MP3 320k"
            }
        } else {
            when (binding.chipGroupVideoQuality.checkedChipId) {
                R.id.chip1080 -> "1080p MP4"
                R.id.chip720 -> "720p MP4"
                R.id.chip480 -> "480p MP4"
                R.id.chip360 -> "360p MP4"
                else -> "Best MP4"
            }
        }
    }

    private fun setDownloadingUi(active: Boolean) {
        binding.btnDownload.isEnabled = !active
        binding.btnFetchInfo.isEnabled = !active
        binding.btnCancel.visibility = if (active) View.VISIBLE else View.GONE
        binding.btnCancel.isEnabled = active
    }

    private fun saveToMediaStore(file: File): Uri? {
        val mime = MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension(file.extension.lowercase(Locale.US))
            ?: "application/octet-stream"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, file.name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/VDL")
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        val out = contentResolver.openOutputStream(uri) ?: return null
        out.use { output -> file.inputStream().use { input -> input.copyTo(output) } }
        return uri
    }

    private fun openHistoryItem(item: DownloadHistoryItem) {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(item.uriString), item.mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "ফাইল ওপেন করুন"))
        } catch (_: Exception) {
            showToast("ফাইলটি ওপেন করার অ্যাপ পাওয়া যায়নি")
        }
    }

    private fun shareHistoryItem(item: DownloadHistoryItem) {
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = item.mimeType
                putExtra(Intent.EXTRA_STREAM, Uri.parse(item.uriString))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "শেয়ার করুন"))
        } catch (_: Exception) {
            showToast("শেয়ার করা সম্ভব হয়নি")
        }
    }

    private fun removeHistoryItem(item: DownloadHistoryItem) {
        val idx = historyItems.indexOfFirst { it.id == item.id }
        if (idx >= 0) {
            historyItems.removeAt(idx)
            historyStore.saveAll(historyItems)
            historyAdapter.notifyItemRemoved(idx)
            refreshHistoryEmptyState()
            updateHistoryTabTitle()
        }
    }

    private fun refreshHistoryEmptyState() {
        val empty = historyItems.isEmpty()
        binding.emptyHistoryView.visibility = if (empty) View.VISIBLE else View.GONE
        binding.rvHistory.visibility = if (empty) View.GONE else View.VISIBLE
        binding.tvHistoryCount.text = "সম্পন্ন ডাউনলোড (${historyItems.size})"
    }

    private fun updateHistoryTabTitle() {
        binding.tabLayout.getTabAt(1)?.text = "ইতিহাস (${historyItems.size})"
    }

    private fun showToast(message: String) {
        Snackbar.make(binding.root, message, Snackbar.LENGTH_SHORT).show()
    }
}
