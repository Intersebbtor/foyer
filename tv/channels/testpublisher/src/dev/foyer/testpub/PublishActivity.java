package dev.foyer.testpub;

import android.app.Activity;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Intent;
import android.media.tv.TvContract;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

/**
 * Test publisher for Foyer task D. Launch with no extras: creates a preview channel with 3 programs and
 * one watch-next program. Action dev.foyer.testpub.PLAY just logs that it was opened.
 * Extra "clear" = true removes everything first.
 */
public class PublishActivity extends Activity {
    private static final String TAG = "FoyerTestPub";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent i = getIntent();
        if ("dev.foyer.testpub.PLAY".equals(i.getAction())) {
            Log.i(TAG, "PLAY opened: " + i.getData());
            finish();
            return;
        }
        try {
            publish();
        } catch (Throwable t) {
            Log.e(TAG, "publish failed", t);
        }
        finish();
    }

    private void publish() {
        ContentValues ch = new ContentValues();
        ch.put(TvContract.Channels.COLUMN_INPUT_ID, "dev.foyer.testpub/.None");
        ch.put(TvContract.Channels.COLUMN_TYPE, TvContract.Channels.TYPE_PREVIEW);
        ch.put(TvContract.Channels.COLUMN_DISPLAY_NAME, "Foyer Testkanal");
        ch.put(TvContract.Channels.COLUMN_APP_LINK_INTENT_URI, "foyer-test://channel");
        Uri chUri = getContentResolver().insert(TvContract.Channels.CONTENT_URI, ch);
        Log.i(TAG, "channel uri=" + chUri);
        long chId = ContentUris.parseId(chUri);
        for (int n = 1; n <= 3; n++) {
            ContentValues p = new ContentValues();
            p.put(TvContract.PreviewPrograms.COLUMN_CHANNEL_ID, chId);
            p.put(TvContract.PreviewPrograms.COLUMN_TYPE, TvContract.PreviewPrograms.TYPE_MOVIE);
            p.put(TvContract.PreviewPrograms.COLUMN_TITLE, "Testfilm " + n);
            p.put(TvContract.PreviewPrograms.COLUMN_SHORT_DESCRIPTION, "Beschreibung " + n);
            p.put(TvContract.PreviewPrograms.COLUMN_POSTER_ART_ASPECT_RATIO, TvContract.PreviewPrograms.ASPECT_RATIO_2_3);
            p.put(TvContract.PreviewPrograms.COLUMN_INTENT_URI,
                    new Intent("dev.foyer.testpub.PLAY", Uri.parse("foyer-test://movie/" + n)).toUri(Intent.URI_INTENT_SCHEME));
            p.put(TvContract.PreviewPrograms.COLUMN_WEIGHT, 100 - n);
            Uri u = getContentResolver().insert(TvContract.PreviewPrograms.CONTENT_URI, p);
            Log.i(TAG, "preview program uri=" + u);
        }
        ContentValues w = new ContentValues();
        w.put(TvContract.WatchNextPrograms.COLUMN_TYPE, TvContract.WatchNextPrograms.TYPE_MOVIE);
        w.put(TvContract.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE, TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE);
        w.put(TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, System.currentTimeMillis());
        w.put(TvContract.WatchNextPrograms.COLUMN_TITLE, "Weiterschauen Film");
        w.put(TvContract.WatchNextPrograms.COLUMN_DURATION_MILLIS, 6000000);
        w.put(TvContract.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, 1500000);
        w.put(TvContract.WatchNextPrograms.COLUMN_INTENT_URI,
                new Intent("dev.foyer.testpub.PLAY", Uri.parse("foyer-test://continue/1")).toUri(Intent.URI_INTENT_SCHEME));
        Uri wu = getContentResolver().insert(TvContract.WatchNextPrograms.CONTENT_URI, w);
        Log.i(TAG, "watch next uri=" + wu);
        dump("channels", TvContract.Channels.CONTENT_URI);
        dump("preview_programs", TvContract.PreviewPrograms.CONTENT_URI);
        dump("watch_next", TvContract.WatchNextPrograms.CONTENT_URI);
    }

    /** Reads back as the owning package, to prove the rows exist. */
    private void dump(String name, Uri uri) {
        try (android.database.Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            Log.i(TAG, "readback " + name + " count=" + (c == null ? -1 : c.getCount()));
        } catch (Throwable t) {
            Log.i(TAG, "readback " + name + " EXC " + t);
        }
    }
}
