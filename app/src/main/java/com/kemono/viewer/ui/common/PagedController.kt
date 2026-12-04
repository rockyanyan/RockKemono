package com.kemono.viewer.ui.common

import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.kemono.viewer.data.model.PagedPosts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Scroll-to-load-more controller. Loads run on IO (OkHttp is blocking).
 *
 * The scope must be the *view* lifecycle scope: a page that lands after the
 * fragment view was destroyed used to reach the adapter and crash, which is
 * what made tab switching occasionally fatal.
 */
class PagedController(
    private val scope: CoroutineScope,
    private val recycler: RecyclerView,
    private val columns: Int,
    private val load: suspend (Int) -> PagedPosts?,
    private val onResult: (PagedPosts?) -> Unit,
    private val onError: ((String) -> Unit)? = null,
) {
    private var page = 0
    private var loading = false
    private var hasMore = true
    private var job: Job? = null

    private val listener = object : RecyclerView.OnScrollListener() {
        override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
            if (dy <= 0 || loading || !hasMore) return
            val lm = rv.layoutManager as? GridLayoutManager ?: return
            val last = lm.findLastVisibleItemPosition()
            if (last >= lm.itemCount - columns * 2) loadNext()
        }
    }

    init {
        recycler.addOnScrollListener(listener)
    }

    /** Stop loading and unhook from the RecyclerView. Safe to call twice. */
    fun detach() {
        job?.cancel()
        job = null
        loading = false
        runCatching { recycler.removeOnScrollListener(listener) }
    }

    fun reset() {
        job?.cancel()
        page = 0
        hasMore = true
        loading = false
        loadNext()
    }

    fun loadNext() {
        if (loading || !hasMore) return
        loading = true
        job = scope.launch {
            delay(120)
            val result = withContext(Dispatchers.IO) {
                runCatching { load(page + 1) }
            }
            // The view may be gone by now (tab switch / back press); never touch
            // the adapter in that case.
            if (!scope.isActive) { loading = false; return@launch }
            result.getOrNull()?.let { r ->
                page = r.page
                hasMore = r.hasMore && r.items.isNotEmpty()
                onResult(r)
            } ?: run {
                onError?.invoke(result.exceptionOrNull()?.message ?: "Unknown error")
                onResult(null)
            }
            loading = false
        }
    }
}
