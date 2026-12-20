package dev.foyer.testprobe;

import android.app.Activity;
import android.database.Cursor;
import android.media.tv.TvContract;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

/** Spike probe: queries all TvProvider tables as a plain third-party app and logs row counts or the exception. */
public class ProbeActivity extends Activity {
    private static final String TAG = "FoyerProbe";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (getIntent().getBooleanExtra("request", false)) {
            Log.i(TAG, "requesting READ_TV_LISTINGS");
            requestPermissions(new String[]{"android.permission.READ_TV_LISTINGS"}, 1);
            return;
        }
        run();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        Log.i(TAG, "permission result: " + java.util.Arrays.toString(res));
        run();
    }

    private void run() {
        probe("channels", TvContract.Channels.CONTENT_URI);
        probe("preview_programs", TvContract.PreviewPrograms.CONTENT_URI);
        probe("watch_next", TvContract.WatchNextPrograms.CONTENT_URI);
        probe("programs(EPG)", TvContract.Programs.CONTENT_URI);
        finish();
    }

    private void probe(String name, Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c == null) { Log.i(TAG, name + ": null cursor"); return; }
            StringBuilder sb = new StringBuilder();
            int pk = c.getColumnIndex("package_name");
            int ti = c.getColumnIndex("title");
            if (ti < 0) ti = c.getColumnIndex("display_name");
            while (c.moveToNext()) {
                sb.append(pk >= 0 ? c.getString(pk) : "?").append(":").append(ti >= 0 ? c.getString(ti) : "?").append(" | ");
            }
            Log.i(TAG, name + ": count=" + c.getCount() + " " + sb);
        } catch (Throwable t) {
            Log.i(TAG, name + ": EXC " + t);
        }
    }
}
