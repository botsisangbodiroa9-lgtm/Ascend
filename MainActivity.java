package com.ascend.life;

import android.os.Bundle;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(MonitorPlugin.class);
        super.onCreate(savedInstanceState);
    }
}
