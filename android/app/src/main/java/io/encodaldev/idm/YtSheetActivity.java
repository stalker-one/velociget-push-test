package io.encodaldev.idm;

import android.os.Bundle;
import android.view.View;

/** Download sheet shown on top of the YouTube screen, so choosing a quality never leaves YouTube. */
public class YtSheetActivity extends MainActivity {
    @Override
    protected void onCreate(Bundle b) {
        sheetOnly = true;
        super.onCreate(b);
        View c = findViewById(android.R.id.content);
        if (c != null) c.setVisibility(View.INVISIBLE);
        overridePendingTransition(0, 0);
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(0, 0);
    }
}
