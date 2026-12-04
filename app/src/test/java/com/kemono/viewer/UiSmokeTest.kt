package com.kemono.viewer

import android.os.Looper
import com.kemono.viewer.ui.MainActivity
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Smoke tests for the drawer navigation redesign + history/download entries. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiSmokeTest {

    @Test
    fun mainActivityLaunchesWithDrawerAndHomeFragment() {
        val activity = Robolectric.buildActivity(MainActivity::class.java)
            .setup().start().resume().visible().get()
        shadowOf(Looper.getMainLooper()).idle()
        assert(activity.findViewById<androidx.drawerlayout.widget.DrawerLayout>(R.id.drawer_layout) != null)
        assert(activity.findViewById<com.google.android.material.navigation.NavigationView>(R.id.nav_view) != null)
        assert(activity.supportFragmentManager.fragments.isNotEmpty())
    }

    @Test
    fun drawerHasHistoryAndDownloadEntries() {
        val activity = Robolectric.buildActivity(MainActivity::class.java)
            .setup().start().resume().visible().get()
        shadowOf(Looper.getMainLooper()).idle()
        val nav = activity.findViewById<com.google.android.material.navigation.NavigationView>(R.id.nav_view)
        assert(nav.menu.findItem(R.id.nav_history) != null)
        assert(nav.menu.findItem(R.id.nav_downloads) != null)
        assert(nav.menu.findItem(R.id.nav_saved) != null)
    }

    @Test
    fun selectingHistoryAndDownloadsSwapsFragments() {
        val activity = Robolectric.buildActivity(MainActivity::class.java)
            .setup().start().resume().visible().get()
        shadowOf(Looper.getMainLooper()).idle()
        activity.findViewById<com.google.android.material.navigation.NavigationView>(R.id.nav_view)
            .setCheckedItem(R.id.nav_history)
        activity.onNavigationItemSelected(
            activity.findViewById<com.google.android.material.navigation.NavigationView>(R.id.nav_view)
                .menu.findItem(R.id.nav_history)
        )
        shadowOf(Looper.getMainLooper()).idle()
        assert(activity.supportFragmentManager.fragments.any { it is com.kemono.viewer.ui.history.HistoryFragment })
        activity.onNavigationItemSelected(
            activity.findViewById<com.google.android.material.navigation.NavigationView>(R.id.nav_view)
                .menu.findItem(R.id.nav_downloads)
        )
        shadowOf(Looper.getMainLooper()).idle()
        assert(activity.supportFragmentManager.fragments.any { it is com.kemono.viewer.ui.download.DownloadFragment })
    }

    /** The home toolbar must expose both random actions, and only on home. */
    @Test
    fun randomMenuIsPresentOnHomeOnly() {
        val activity = Robolectric.buildActivity(MainActivity::class.java)
            .setup().start().resume().visible().get()
        shadowOf(Looper.getMainLooper()).idle()
        val menu = activity.findViewById<androidx.appcompat.widget.Toolbar>(R.id.toolbar).menu
        assert(menu.findItem(R.id.nav_random_post) != null)
        assert(menu.findItem(R.id.nav_random_creator) != null)
        assert(menu.findItem(R.id.nav_random_post).isVisible)

        // Leaving home hides them again.
        activity.onNavigationItemSelected(
            activity.findViewById<com.google.android.material.navigation.NavigationView>(R.id.nav_view)
                .menu.findItem(R.id.nav_downloads)
        )
        shadowOf(Looper.getMainLooper()).idle()
        val after = activity.findViewById<androidx.appcompat.widget.Toolbar>(R.id.toolbar).menu
        assert(!after.findItem(R.id.nav_random_post).isVisible)
    }

    /** Search exposes the post/creator switch and the platform chip row. */
    @Test
    fun searchHasModeAndPlatformFilters() {
        val activity = Robolectric.buildActivity(MainActivity::class.java)
            .setup().start().resume().visible().get()
        shadowOf(Looper.getMainLooper()).idle()
        activity.onNavigationItemSelected(
            activity.findViewById<com.google.android.material.navigation.NavigationView>(R.id.nav_view)
                .menu.findItem(R.id.nav_search)
        )
        shadowOf(Looper.getMainLooper()).idle()

        assert(activity.findViewById<android.widget.EditText>(R.id.etQuery) != null)
        assert(activity.findViewById<com.google.android.material.chip.Chip>(R.id.chipPosts) != null)
        assert(activity.findViewById<com.google.android.material.chip.Chip>(R.id.chipCreators) != null)

        // "All" plus one chip per mirrored service.
        val group = activity.findViewById<com.google.android.material.chip.ChipGroup>(R.id.groupPlatform)
        assert(group.childCount == com.kemono.viewer.data.Repository.SERVICES.size + 1)
    }

    /**
     * Back on the home tab must ask before quitting instead of finishing silently.
     * Regression guard for the "app disappears when I press back" complaint.
     */
    @Test
    fun backOnHomeShowsExitConfirmation() {
        val activity = Robolectric.buildActivity(MainActivity::class.java)
            .setup().start().resume().visible().get()
        shadowOf(Looper.getMainLooper()).idle()

        activity.onBackPressedDispatcher.onBackPressed()
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        assert(dialog != null && dialog.isShowing) { "exit dialog must be visible" }
        assert(!activity.isFinishing) { "activity must stay alive until confirmed" }
    }

    /** Pressing back on a non-home tab returns home first, without a dialog. */
    @Test
    fun backOnOtherTabReturnsHomeFirst() {
        val activity = Robolectric.buildActivity(MainActivity::class.java)
            .setup().start().resume().visible().get()
        shadowOf(Looper.getMainLooper()).idle()
        activity.onNavigationItemSelected(
            activity.findViewById<com.google.android.material.navigation.NavigationView>(R.id.nav_view)
                .menu.findItem(R.id.nav_downloads)
        )
        shadowOf(Looper.getMainLooper()).idle()

        activity.onBackPressedDispatcher.onBackPressed()
        shadowOf(Looper.getMainLooper()).idle()

        assert(activity.supportFragmentManager.fragments.any { it is com.kemono.viewer.ui.home.HomeFragment })
        assert(!activity.isFinishing)
    }

    /** CreatorActivity must be declared in the manifest, or tapping a creator crashes. */
    @Test
    fun creatorActivityIsDeclared() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val intent = android.content.Intent(ctx, com.kemono.viewer.ui.creator.CreatorActivity::class.java)
        assert(ctx.packageManager.resolveActivity(intent, 0) != null) {
            "CreatorActivity is missing from AndroidManifest.xml"
        }
    }
}
