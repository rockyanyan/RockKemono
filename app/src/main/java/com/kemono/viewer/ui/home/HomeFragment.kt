package com.kemono.viewer.ui.home

import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.kemono.viewer.R
import com.kemono.viewer.data.Repository
import com.kemono.viewer.data.model.PagedPosts
import com.kemono.viewer.ui.common.BaseListFragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Newest galleries, newest first, with a random recommendation banner that
 *  changes on every pull-to-refresh. */
class HomeFragment : BaseListFragment() {
    override fun layoutRes(): Int = R.layout.fragment_home
    override suspend fun fetch(page: Int): PagedPosts = Repository.latest(page)

    private var randomRequested = false

    override fun loadBanner() {
        // Show the first list item immediately as a placeholder.
        super.loadBanner()
        // Then replace it with a random gallery — once per refresh, not once per page,
        // otherwise every scroll would fire another pair of API calls.
        if (randomRequested) return
        randomRequested = true
        viewLifecycleOwner.lifecycleScope.launch {
            val random = withContext(Dispatchers.IO) {
                runCatching { Repository.randomCoveredPost() }.getOrNull()
            }
            if (isAdded && random != null) showBanner(random)
        }
    }

    override fun onRefresh() {
        // A pull-to-refresh should roll a new recommendation.
        randomRequested = false
    }

    /** Called from the toolbar menu: jump straight to a random post. */
    fun openRandomPost() {
        val ctx = context ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val ref = withContext(Dispatchers.IO) {
                runCatching { Repository.randomPost() }.getOrNull()
            }
            if (!isAdded) return@launch
            if (ref == null) {
                Toast.makeText(ctx, R.string.random_failed, Toast.LENGTH_SHORT).show()
                return@launch
            }
            com.kemono.viewer.ui.detail.DetailActivity.open(ctx, ref.service, ref.user, ref.postId)
        }
    }

    /** Called from the toolbar menu: jump straight to a random creator. */
    fun openRandomCreator() {
        val ctx = context ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val ref = withContext(Dispatchers.IO) {
                runCatching { Repository.randomCreator() }.getOrNull()
            }
            if (!isAdded) return@launch
            if (ref == null) {
                Toast.makeText(ctx, R.string.random_failed, Toast.LENGTH_SHORT).show()
                return@launch
            }
            com.kemono.viewer.ui.creator.CreatorActivity.open(ctx, ref.service, ref.user, "")
        }
    }
}
