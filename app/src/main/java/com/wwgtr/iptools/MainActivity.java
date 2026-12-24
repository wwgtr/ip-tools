package com.wwgtr.iptools;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;

public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int pad = (int) (12 * getResources().getDisplayMetrics().density);
        list.setPadding(pad, pad, pad, pad);
        for (Tool t : Tool.values()) {
            Button b = new Button(this);
            b.setText(t.title);
            b.setTextSize(17);
            b.setMinHeight(pad * 5);
            b.setOnClickListener(v -> startActivity(
                    new Intent(this, ToolActivity.class).putExtra("tool", t.name())));
            list.addView(b);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        setContentView(scroll);
    }
}
