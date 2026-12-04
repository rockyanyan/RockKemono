package com.kemono.viewer.ui

import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.ActionBarDrawerToggle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.GravityCompat
import androidx.fragment.app.Fragment
import com.kemono.viewer.R
import com.kemono.viewer.databinding.ActivityMainBinding
import com.kemono.viewer.ui.download.DownloadFragment
import com.kemono.viewer.ui.explore.ExploreFragment
import com.kemono.viewer.ui.history.HistoryFragment
import com.kemono.viewer.ui.home.HomeFragment
import com.kemono.viewer.ui.saved.SavedFragment
import com.kemono.viewer.ui.search.SearchFragment
import com.kemono.viewer.ui.settings.SettingsActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.navigation.NavigationView

/** Main screen: navigation drawer + single fragment container. */
class MainActivity : AppCompatActivity(), NavigationView.OnNavigationItemSelectedListener {
    private lateinit var b: ActivityMainBinding
    private var currentNavId: Int = R.id.nav_home
    private var exitDialog: androidx.appcompat.app.AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        setSupportActionBar(b.toolbar)

        val toggle = ActionBarDrawerToggle(
            this, b.drawerLayout, b.toolbar,
            R.string.nav_drawer_open, R.string.nav_drawer_close
        )
        b.drawerLayout.addDrawerListener(toggle)
        toggle.syncState()
        b.navView.setNavigationItemSelectedListener(this)

        if (savedInstanceState == null) {
            showFragment(R.id.nav_home)
        } else {
            currentNavId = savedInstanceState.getInt("navId", R.id.nav_home)
            b.navView.setCheckedItem(currentNavId)
            applyTitle(currentNavId)
        }
        installBackHandler()
    }

    /**
     * Back closes the drawer, then returns to Home, then asks before quitting.
     * Registered through the dispatcher so it also works on API 33+.
     */
    private fun installBackHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (b.drawerLayout.isDrawerOpen(GravityCompat.START)) {
                    b.drawerLayout.closeDrawer(GravityCompat.START)
                    return
                }
                if (currentNavId != R.id.nav_home) {
                    showFragment(R.id.nav_home)
                    return
                }
                confirmExit()
            }
        })
    }

    /** Quit confirmation. Kept as a field so a double back press cannot stack dialogs. */
    private fun confirmExit() {
        if (exitDialog?.isShowing == true) return
        exitDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.confirm_exit_title)
            .setMessage(R.string.confirm_exit_message)
            .setPositiveButton(R.string.action_exit) { _, _ ->
                exitDialog = null
                finishAndRemoveTask()
            }
            .setNegativeButton(R.string.action_stay) { _, _ -> exitDialog = null }
            .setOnCancelListener { exitDialog = null }
            .show()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_home, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        // Random actions only make sense on the home feed.
        val onHome = currentNavId == R.id.nav_home
        menu.findItem(R.id.nav_random_post)?.isVisible = onHome
        menu.findItem(R.id.nav_random_creator)?.isVisible = onHome
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        val current = supportFragmentManager.findFragmentById(R.id.fcv_main)
        when (item.itemId) {
            R.id.nav_random_post -> {
                (current as? HomeFragment)?.openRandomPost()
                return true
            }
            R.id.nav_random_creator -> {
                (current as? HomeFragment)?.openRandomCreator()
                return true
            }
        }
        return super.onOptionsItemSelected(item)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("navId", currentNavId)
        super.onSaveInstanceState(outState)
    }

    private fun newFragment(itemId: Int): Fragment = when (itemId) {
        R.id.nav_explore -> ExploreFragment()
        R.id.nav_search -> SearchFragment()
        R.id.nav_saved -> SavedFragment()
        R.id.nav_history -> HistoryFragment()
        R.id.nav_downloads -> DownloadFragment()
        else -> HomeFragment()
    }

    /**
     * Swap the visible tab. [commitAllowingStateLoss] avoids the classic
     * "Can not perform this action after onSaveInstanceState" crash when a tap
     * lands while the activity is being recreated.
     */
    private fun showFragment(itemId: Int) {
        if (supportFragmentManager.isStateSaved) return
        supportFragmentManager.beginTransaction()
            .replace(R.id.fcv_main, newFragment(itemId))
            .commitAllowingStateLoss()
        currentNavId = itemId
        b.navView.setCheckedItem(itemId)
        invalidateOptionsMenu()
        applyTitle(itemId)
    }

    private fun applyTitle(itemId: Int) {
        title = when (itemId) {
            R.id.nav_explore -> getString(R.string.tab_explore)
            R.id.nav_search -> getString(R.string.tab_search)
            R.id.nav_saved -> getString(R.string.tab_saved)
            R.id.nav_history -> getString(R.string.tab_history)
            R.id.nav_downloads -> getString(R.string.tab_downloads)
            else -> getString(R.string.app_name)
        }
    }

    override fun onNavigationItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.nav_settings -> startActivity(Intent(this, SettingsActivity::class.java))
            else -> showFragment(item.itemId)
        }
        b.drawerLayout.closeDrawer(GravityCompat.START)
        return true
    }
}
