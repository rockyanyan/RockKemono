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
}
