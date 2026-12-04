package com.kemono.viewer

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.os.Looper
import android.graphics.drawable.BitmapDrawable
import androidx.test.core.app.ApplicationProvider
import com.kemono.viewer.data.Settings
import com.kemono.viewer.data.download.DownloadStore
import com.kemono.viewer.data.download.DownloadTask
import com.kemono.viewer.data.model.PostCard
import com.kemono.viewer.data.store.FavoriteStore
import com.kemono.viewer.data.store.HistoryStore
import com.kemono.viewer.ui.MainActivity
import com.kemono.viewer.ui.explore.ExploreFragment
import com.kemono.viewer.ui.home.HomeFragment
import com.kemono.viewer.ui.settings.SettingsActivity
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Renders the real layouts to PNG with Robolectric's native graphics mode, so the
 * README screenshots show the actual View tree rather than mock-ups.
 *
 * The activities/fragments really run through measure → layout → draw; only the
 * cover images are swapped for locally generated gradients, because network access
 * is not reliable inside the test JVM.
 *
 * Run: gradle :app:testDebugUnitTest --tests "com.kemono.viewer.ScreenshotTest"
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h780dp-xxhdpi")
class ScreenshotTest {

    // The JVM cannot create directories under E:\KEMONO on this machine, so the test writes
    // into the scratch tree and a PowerShell step copies the PNGs into docs/screenshots.
    private val outDir = File("E:/rule34/_work/kemono_shots")

    /** Deterministic demo data so every run produces identical screenshots. */
    private val demoPosts: List<PostCard> = listOf(
        "Sakura Miko — Cherry Blossom Set" to "patreon",
        "Hoshino Ai — Idol Stage" to "fanbox",
        "Zero Two — Code 002 Collection" to "gumroad",
        "Kato Megumi — Cat Cafe" to "patreon",
        "Yuzu & Kotori — Winter Date" to "fantia",
        "Asuna — Knights of Blood" to "fanbox",
        "Rem — Re:Zero Special" to "patreon",
        "Miku Nakano — The Quints" to "gumroad",
    ).mapIndexed { idx, (title, service) ->
        PostCard(
            id = (1000 + idx).toString(),
            title = title,
            service = service,
            user = "creator_${idx + 1}",
            date = "2026-11-${(28 - idx).toString().padStart(2, '0')}T10:00:00",
            cover = "",
            hasVideo = idx % 3 == 1,
            fileCount = 4 + idx,
        )
    }

    /** Creators shown by the author-search screenshot. */
    private val demoCreators: List<com.kemono.viewer.data.model.CreatorItem> = listOf(
        Triple("sakura_miko", "Sakura Miko", "patreon"),
        Triple("miko_art", "Miko Artworks", "fanbox"),
        Triple("mikopuri", "Mikopuri Studio", "gumroad"),
        Triple("miko_nsfw", "Miko NSFW Vault", "fantia"),
        Triple("sakura_miko_archive", "Sakura Miko Archive", "patreon"),
        Triple("miko.fan", "Miko Fan Club", "boosty"),
        Triple("miko_draws", "Miko Draws", "subscribestar"),
        Triple("hatsune_miko", "Hatsune Miko", "fanbox"),
        Triple("mikomiko", "MikoMiko", "gumroad"),
        Triple("miko_official", "Miko Official", "patreon"),
    ).map { (user, name, service) ->
        com.kemono.viewer.data.model.CreatorItem(service = service, user = user, name = name)
    }

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        Settings.init(ctx)
        DownloadStore.init(ctx)
        FavoriteStore.init(ctx)
        HistoryStore.init(ctx)
        outDir.mkdirs()
    }

    /** Push demo cards into the live HomeFragment adapter, bypassing the network. */
    private fun injectDemoPosts(activity: MainActivity) {
        val frag = activity.supportFragmentManager.fragments.firstOrNull { it is HomeFragment } ?: return
        val adapterField = com.kemono.viewer.ui.common.BaseListFragment::class.java
            .getDeclaredField("adapter").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val adapter = adapterField.get(frag) as? androidx.recyclerview.widget.ListAdapter<PostCard, *> ?: return
        adapter.submitList(demoPosts)
        // Drive the real banner code path so the shot shows the same header a user sees:
        // demo cards carry no cover, so Coil falls back to the brand artwork.
        val showBanner = com.kemono.viewer.ui.common.BaseListFragment::class.java
            .getDeclaredMethod("showBanner", PostCard::class.java).apply { isAccessible = true }
        showBanner.invoke(frag, demoPosts.first())
    }

    /** A soft gradient stand-in for a real cover. */
    private fun coverBitmap(seed: Int, w: Int = 480, h: Int = 360): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val hues = intArrayOf(
            0xFF2B3A67.toInt(), 0xFF6B3F6B.toInt(), 0xFF2E5A57.toInt(),
            0xFF7A4B2B.toInt(), 0xFF3D4A7A.toInt(), 0xFF5A2E4A.toInt(),
        )
        c.drawColor(hues[seed % hues.size])
        val blobs = arrayOf(
            0x66FFFFFF to (w * 0.3f to h * 0.35f),
            0x44FFB0C0 to (w * 0.72f to h * 0.55f),
            0x3380C0FF to (w * 0.5f to h * 0.8f),
        )
        blobs.forEachIndexed { i, (color, pos) ->
            val paint = android.graphics.Paint().apply {
                this.color = color
                isAntiAlias = true
            }
            c.drawCircle(pos.first, pos.second, (60 + (seed + i) * 9).toFloat(), paint)
        }
        return bmp
    }

    private fun fillImages(root: View) {
        // Brand art (nav_avatar, iv_banner_cover) is real drawable content, so it is left alone;
        // only remote cover images get the local gradient stand-in.
        val ids = setOf(R.id.ivCover, R.id.ivImage)
        var i = 0
        fun walk(v: View) {
            if (v is ImageView && v.visibility == View.VISIBLE && v.width > 8 && v.height > 8 && ids.contains(v.id)) {
                v.setImageDrawable(BitmapDrawable(v.resources, coverBitmap(i++)))
            }
            if (v is ViewGroup) for (k in 0 until v.childCount) walk(v.getChildAt(k))
        }
        walk(root)
    }

    private fun idle(times: Int = 10, sleepMs: Long = 80) {
        repeat(times) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(sleepMs)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun layoutPass(root: View, w: Int = 1080, h: Int = 2340) {
        root.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, w, h)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun shoot(activity: Activity, name: String) {
        val root = activity.window.decorView
        layoutPass(root)
        fillImages(root)
        layoutPass(root)
        val bmp = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        val file = File(outDir, "$name.png")
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("SHOT $name -> ${file.absolutePath} ${file.length()} bytes")
    }

    private fun chooseTab(activity: MainActivity, itemId: Int) {
        val item = activity.findViewById<com.google.android.material.navigation.NavigationView>(R.id.nav_view)
            .menu.findItem(itemId) ?: return
        activity.onNavigationItemSelected(item)
        idle(6)
    }

    @Test
    fun home() {
        val a = Robolectric.buildActivity(MainActivity::class.java)
            .setup().start().resume().visible().get()
        idle(6)
        injectDemoPosts(a)
        idle(6)
        shoot(a, "01_home")
    }

    @Test
    fun drawer() {
        val a = Robolectric.buildActivity(MainActivity::class.java)
            .setup().start().resume().visible().get()
        idle(6)
        val dl = a.findViewById<androidx.drawerlayout.widget.DrawerLayout>(R.id.drawer_layout)
        dl.openDrawer(androidx.core.view.GravityCompat.START, false)
        idle(6)
        shoot(a, "02_drawer")
    }

    /** Feed the Explore tag cloud with fixed data (the real screen calls the API). */
    private fun injectExploreContent(activity: MainActivity) {
        val frag = activity.supportFragmentManager.fragments.firstOrNull { it is ExploreFragment } ?: return
        // The fragment keeps its binding in _b and nulls it in onDestroyView.
        val bField = ExploreFragment::class.java.getDeclaredField("_b").apply { isAccessible = true }
        val binding = bField.get(frag) as com.kemono.viewer.databinding.FragmentExploreBinding
        val tags = listOf(
            "nsfw" to 374924, "wip" to 199341, "commission" to 132807,
            "sketch" to 98773, "comic" to 87412, "poll" to 72833,
            "art" to 64863, "nude" to 51204, "anime" to 48871,
            "kemono" to 33120, "original" to 27443, "illustration" to 21887,
        )
        binding.recycler.adapter = ExploreFragment.TagAdapter(tags) { }
        // The real screen kicks off a network refresh; stop the spinner so the shot is clean.
        binding.refresh.isRefreshing = false
        idle(4)
    }

    @Test
    fun explore() {
        val a = Robolectric.buildActivity(MainActivity::class.java)
            .setup().start().resume().visible().get()
        idle(6)
        chooseTab(a, R.id.nav_explore)
        injectExploreContent(a)
        shoot(a, "03_explore")
    }

    @Test
    fun search() {
        val a = Robolectric.buildActivity(MainActivity::class.java)
            .setup().start().resume().visible().get()
        idle(6)
        chooseTab(a, R.id.nav_search)
        idle(4)
        val et = a.findViewById<android.widget.EditText>(R.id.etQuery)
        et?.setText("miko")
        // Highlight a platform chip without triggering the network reload, then feed the
        // grid the demo cards so the shot shows real results rather than the empty state.
        val group = a.findViewById<com.google.android.material.chip.ChipGroup>(R.id.groupPlatform)
        (0 until group.childCount)
            .map { group.getChildAt(it) as com.google.android.material.chip.Chip }
            .firstOrNull { it.text == "fanbox" }
            ?.isChecked = true
        val frag = a.supportFragmentManager.fragments
            .firstOrNull { it is com.kemono.viewer.ui.search.SearchFragment } ?: return
        val adapterField = com.kemono.viewer.ui.search.SearchFragment::class.java
            .getDeclaredField("postAdapter").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val adapter = adapterField.get(frag) as androidx.recyclerview.widget.ListAdapter<PostCard, *>
        adapter.submitList(demoPosts)
        a.findViewById<android.widget.TextView>(R.id.empty)?.visibility = View.GONE
        idle(4)
        shoot(a, "04_search")
    }

    /** Creators mode: the same screen with the author list instead of the grid. */
    @Test
    fun searchCreators() {
        val a = Robolectric.buildActivity(MainActivity::class.java)
            .setup().start().resume().visible().get()
        idle(6)
        chooseTab(a, R.id.nav_search)
        idle(4)
        a.findViewById<android.widget.EditText>(R.id.etQuery)?.setText("miko")
        val frag = a.supportFragmentManager.fragments
            .firstOrNull { it is com.kemono.viewer.ui.search.SearchFragment } ?: return
        // Switch to creator mode without hitting the network, then feed demo rows in.
        val field = com.kemono.viewer.ui.search.SearchFragment::class.java
            .getDeclaredField("creatorAdapter").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val adapter = field.get(frag) as androidx.recyclerview.widget.ListAdapter<com.kemono.viewer.data.model.CreatorItem, *>
        val recycler = a.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.recycler)
        recycler.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(a)
        recycler.adapter = adapter
        a.findViewById<com.google.android.material.chip.Chip>(R.id.chipCreators)?.isChecked = true
        adapter.submitList(demoCreators)
        idle(4)
        shoot(a, "10_creators")
    }

    @Test
    fun saved() {
        demoPosts.take(4).forEach { FavoriteStore.toggle(it) }
        val a = Robolectric.buildActivity(MainActivity::class.java)
            .setup().start().resume().visible().get()
        idle(6)
        chooseTab(a, R.id.nav_saved)
        idle(4)
        shoot(a, "06_saved")
    }

    @Test
    fun history() {
        demoPosts.take(5).forEach { HistoryStore.add(it) }
        val a = Robolectric.buildActivity(MainActivity::class.java)
            .setup().start().resume().visible().get()
        idle(6)
        chooseTab(a, R.id.nav_history)
        idle(4)
        shoot(a, "07_history")
    }

    @Test
    fun downloads() {
        val demo = listOf(
            DownloadTask(
                id = 1L, url = "https://n3.kemono.cr/data/ab/cd/photo_01.jpg", fileName = "photo_01.jpg",
                filePath = "/storage/emulated/0/Download/RockKemono/photo_01.jpg",
                totalBytes = 8_400_320L, doneBytes = 8_400_320L,
                status = DownloadTask.STATUS_DONE, mime = "image/jpeg",
            ),
            DownloadTask(
                id = 2L, url = "https://n2.kemono.cr/data/ef/01/full_set.zip", fileName = "full_set.zip",
                filePath = "/storage/emulated/0/Download/RockKemono/full_set.zip",
                totalBytes = 1_288_490_188L, doneBytes = 611_240_000L,
                status = DownloadTask.STATUS_RUNNING, mime = "application/zip",
            ),
            DownloadTask(
                id = 3L, url = "https://n3.kemono.cr/data/aa/bb/clip.mp4", fileName = "clip.mp4",
                filePath = "/storage/emulated/0/Download/RockKemono/clip.mp4",
                totalBytes = 251_658_240L, doneBytes = 88_080_384L,
                status = DownloadTask.STATUS_FAILED, mime = "video/mp4",
                error = "Network timeout",
            ),
        )
        demo.forEach { DownloadStore.upsert(it) }
        val a = Robolectric.buildActivity(MainActivity::class.java)
            .setup().start().resume().visible().get()
        idle(6)
        chooseTab(a, R.id.nav_downloads)
        idle(4)
        shoot(a, "08_downloads")
    }

    /**
     * The detail screen fetches over the network in onCreate, which the test JVM cannot do,
     * so this renders the real layout and fills the views the way DetailActivity would.
     */
    @Test
    fun detail() {
        val a = Robolectric.buildActivity(MainActivity::class.java)
            .setup().start().resume().visible().get()
        idle(4)
        val ctx = a as android.content.Context
        val b = com.kemono.viewer.databinding.ActivityVideoDetailBinding
            .inflate(android.view.LayoutInflater.from(ctx), null, false)

        b.tvTitle.text = "Sakura Miko — Cherry Blossom Set"
        b.tvCreator.text = "sakura_miko"
        b.tvCreator.visibility = View.VISIBLE
        b.tvMeta.text = "sakura_miko (patreon)\n2026-11-28\n12 files · 3 videos"
        b.chipContainer.removeAllViews()
        listOf("hololive", "sakura-miko", "cosplay", "full-set", "4k").forEach { tag ->
            val chip = com.google.android.material.chip.Chip(ctx).apply { text = tag }
            b.chipContainer.addView(chip)
        }
        b.tvDownloadHeader.visibility = View.VISIBLE
        b.downloadContainer.removeAllViews()
        listOf("full_set.zip", "cherry_blossom_4k.zip").forEach { name ->
            val btn = com.google.android.material.button.MaterialButton(ctx).apply {
                text = name
                isAllCaps = false
            }
            b.downloadContainer.addView(btn)
        }
        b.tvGalleryHeader.text = "Gallery (9)"
        b.galleryRecycler.layoutManager = androidx.recyclerview.widget.GridLayoutManager(ctx, 3)
        b.galleryRecycler.adapter = com.kemono.viewer.ui.detail.DetailActivity.ImageAdapter(
            List(9) { "" },
        ) { }
        b.tvVideosHeader.visibility = View.VISIBLE
        b.videoContainer.removeAllViews()
        val vid = com.google.android.material.button.MaterialButton(ctx).apply {
            text = "Videos: clip_01.mp4"
            isAllCaps = false
        }
        b.videoContainer.addView(vid)

        val root = b.root
        root.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, 1080, 2340)
        shadowOf(Looper.getMainLooper()).idle()
        fillImages(root)
        root.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, 1080, 2340)
        val bmp = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        val file = File(outDir, "05_detail.png")
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("SHOT 05_detail -> ${file.absolutePath} ${file.length()} bytes")
    }

    @Test
    fun settings() {
        val a = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        idle(8)
        shoot(a, "09_settings")
    }

    /** Quit confirmation dialog, shown when back is pressed on the home tab. */
    @Test
    fun exitDialog() {
        val a = Robolectric.buildActivity(MainActivity::class.java)
            .setup().start().resume().visible().get()
        idle(6)
        injectDemoPosts(a)
        idle(4)
        a.onBackPressedDispatcher.onBackPressed()
        idle(6)
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        val window = (dialog as? android.app.Dialog)?.window
        if (window != null) {
            // Size the dialog window like a real device so the shot is representative.
            val root = window.decorView
            root.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(2340, android.view.View.MeasureSpec.AT_MOST),
            )
            root.layout(0, 0, 1080, root.measuredHeight)
            val bitmap = android.graphics.Bitmap.createBitmap(1080, 2340, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            canvas.drawColor(0x66000000)
            root.draw(canvas)
            outDir.mkdirs()
            java.io.FileOutputStream(File(outDir, "11_exit.png")).use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }
}
