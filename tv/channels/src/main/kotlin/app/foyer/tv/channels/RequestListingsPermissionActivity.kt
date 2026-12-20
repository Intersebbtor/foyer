package app.foyer.tv.channels

import android.app.Activity
import android.os.Bundle
import app.foyer.tv.core.FoyerGraph

/** Transparent activity that shows the READ_TV_LISTINGS dialog and refreshes the rows afterwards. */
class RequestListingsPermissionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (ContentRowsInfo.isGranted(this)) {
            done()
        } else if (savedInstanceState == null) {
            requestPermissions(arrayOf(ContentRowsInfo.PERMISSION), REQUEST_CODE)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        done()
    }

    private fun done() {
        FoyerGraph.contentRows.refresh()
        finish()
    }

    private companion object {
        const val REQUEST_CODE = 41
    }
}
