package app.mobilebrowser

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** A button in the control center that opens the app with the search box up. */
class SearchTile : TileService() {
    // It starts something rather than being on or off, so it always rests.
    override fun onStartListening() { qsTile?.apply { state = Tile.STATE_INACTIVE; updateTile() } }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse("mbrowser://new"), this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE))
        else @Suppress("DEPRECATION") startActivityAndCollapse(i)
    }

    companion object {
        /** Has Android offer to put the button there. [said] gets what to tell afterwards, if anything. */
        fun offer(c: Context, said: (String) -> Unit) {
            val how = "Edit your control center and drag Start a Search into it"
            if (Build.VERSION.SDK_INT < 33) return said(how)
            runCatching {
                c.getSystemService(StatusBarManager::class.java).requestAddTileService(ComponentName(c, SearchTile::class.java), c.getString(R.string.tile_search), Icon.createWithResource(c, R.drawable.ic_search), c.mainExecutor) { r ->
                    when (r) {
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> said("It's in your control center already")
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> said("Added to your control center")
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> {}
                        else -> said(how)
                    }
                }
            }.onFailure { said(how) }
        }
    }
}
