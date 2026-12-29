package pl.maciek.sluchacz;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/** Odbiera „Udostępnij” z TikToka i przekazuje link do głównego okna. */
public final class ShareActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String t = getIntent().getStringExtra(Intent.EXTRA_TEXT);
        startActivity(new Intent(this, MainActivity.class).setAction(MainActivity.LOOK).putExtra("target", t == null ? "" : t)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }
}
