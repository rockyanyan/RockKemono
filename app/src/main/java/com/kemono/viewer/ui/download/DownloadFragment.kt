package com.kemono.viewer.ui.download

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.kemono.viewer.R
import com.kemono.viewer.data.download.DownloadService
import com.kemono.viewer.data.download.DownloadStore
import com.kemono.viewer.data.download.DownloadTask
import com.kemono.viewer.databinding.FragmentDownloadBinding
import com.kemono.viewer.databinding.ItemDownloadBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Download manager: progress, cancel/retry, and opening finished files. */
class DownloadFragment : Fragment() {
    private var _b: FragmentDownloadBinding? = null
    private var adapter: DownloadAdapter? = null
    private var pollJob: Job? = null

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        val bind = FragmentDownloadBinding.inflate(i, c, false)
        _b = bind
        return bind.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val bind = _b ?: return
        adapter = DownloadAdapter { task -> handleAction(task) }
        bind.recycler.layoutManager = LinearLayoutManager(requireContext())
        bind.recycler.adapter = adapter
        bind.btnRetryAll.setOnClickListener {
            val ctx = context ?: return@setOnClickListener
            DownloadService.retryAll(ctx)
            Toast.makeText(ctx, R.string.download_started, Toast.LENGTH_SHORT).show()
        }
        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
        startPolling()
    }

    override fun onPause() {
        super.onPause()
        stopPolling()
    }

    override fun onDestroyView() {
        stopPolling()
        _b?.recycler?.adapter = null
        adapter = null
        _b = null
        super.onDestroyView()
    }

    private fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    private fun startPolling() {
        stopPolling()
        // View scope: the loop dies with the view instead of leaking the fragment.
        pollJob = viewLifecycleOwner.lifecycleScope.launch {
            while (isActive) {
                delay(1000L)
                refresh()
            }
        }
    }

    private fun refresh() {
        val ad = adapter ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val list = withContext(Dispatchers.IO) { DownloadStore.all() }
            val bind = _b ?: return@launch
            ad.submitList(list)
            bind.empty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
            val active = list.count {
                it.status == DownloadTask.STATUS_RUNNING || it.status == DownloadTask.STATUS_PENDING
            }
            bind.tvCount.text = getString(R.string.download_count, list.size, active)
        }
    }

    private fun handleAction(task: DownloadTask) {
        val ctx = context ?: return
        when (task.status) {
            DownloadTask.STATUS_PENDING, DownloadTask.STATUS_RUNNING -> DownloadService.cancel(ctx, task.id)
            DownloadTask.STATUS_DONE -> openFile(task)
            else -> {
                DownloadService.cancel(ctx, task.id)
                DownloadStore.remove(task.id)
                refresh()
            }
        }
    }

    private fun openFile(task: DownloadTask) {
        val ctx = context ?: return
        val path = task.filePath
        if (path.isBlank()) {
            Toast.makeText(ctx, R.string.download_failed, Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            val uri: Uri = when {
                path.startsWith("content://") -> Uri.parse(path)
                !File(path).exists() -> {
                    Toast.makeText(ctx, R.string.download_failed, Toast.LENGTH_SHORT).show()
                    return
                }
                path.contains("/external_files/") || path.contains("/files/") -> {
                    val rel = path.substringAfter("files/")
                    FileProvider.getUriForFile(
                        ctx,
                        "${ctx.packageName}.fileprovider",
                        File(ctx.getExternalFilesDir(null), rel),
                    )
                }
                else -> FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", File(path))
            }
            val mime = task.mime.ifEmpty { "application/octet-stream" }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            startActivity(intent)
        }.onFailure {
            Toast.makeText(ctx, R.string.open_url_failed, Toast.LENGTH_SHORT).show()
        }
    }

    class DownloadAdapter(
        private val onAction: (DownloadTask) -> Unit,
    ) : ListAdapter<DownloadTask, DownloadAdapter.VH>(Diff()) {

        class VH(val b: ItemDownloadBinding) : RecyclerView.ViewHolder(b.root)

        class Diff : DiffUtil.ItemCallback<DownloadTask>() {
            override fun areItemsTheSame(a: DownloadTask, b: DownloadTask) = a.id == b.id
            override fun areContentsTheSame(a: DownloadTask, b: DownloadTask) =
                a.status == b.status && a.doneBytes == b.doneBytes &&
                    a.totalBytes == b.totalBytes && a.error == b.error
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val b = ItemDownloadBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return VH(b)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val t = getItem(position)
            val b = holder.b
            b.tvName.text = t.fileName
            val ctx = b.root.context
            val p = if (t.totalBytes > 0) (t.doneBytes * 100 / t.totalBytes).toInt().coerceIn(0, 100) else 0
            b.progressBar.progress = p
            b.progressBar.visibility = if (t.status == DownloadTask.STATUS_RUNNING) View.VISIBLE else View.GONE

            val (statusText, iconRes) = when (t.status) {
                DownloadTask.STATUS_PENDING -> ctx.getString(R.string.downloading_idle) to R.drawable.ic_download
                DownloadTask.STATUS_RUNNING -> {
                    val pct = if (t.totalBytes > 0) " $p%" else ""
                    (ctx.getString(R.string.downloading) + pct) to R.drawable.ic_download
                }
                DownloadTask.STATUS_DONE -> ctx.getString(R.string.download_done) to R.drawable.ic_check
                DownloadTask.STATUS_FAILED ->
                    (t.error.ifEmpty { ctx.getString(R.string.download_failed) }) to R.drawable.ic_broken_image
                else -> ctx.getString(R.string.download_failed) to R.drawable.ic_broken_image
            }
            b.tvStatus.text = statusText
            b.ivIcon.setImageResource(iconRes)
            b.btnAction.setImageResource(
                when (t.status) {
                    DownloadTask.STATUS_PENDING, DownloadTask.STATUS_RUNNING -> R.drawable.ic_close
                    DownloadTask.STATUS_DONE -> R.drawable.ic_play
                    else -> R.drawable.ic_delete
                }
            )
            b.btnAction.contentDescription = ctx.getString(
                when (t.status) {
                    DownloadTask.STATUS_DONE -> R.string.download_open
                    DownloadTask.STATUS_PENDING, DownloadTask.STATUS_RUNNING -> R.string.download_cancel
                    else -> R.string.download_remove
                }
            )
            b.btnAction.setOnClickListener { onAction(t) }
        }
    }
}
