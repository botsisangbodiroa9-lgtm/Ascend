# Adds the permissions, the watcher service and the boot receiver to the generated Android manifest.
p = "android/app/src/main/AndroidManifest.xml"
s = open(p, encoding="utf-8").read()

perms = ["POST_NOTIFICATIONS", "PACKAGE_USAGE_STATS", "SYSTEM_ALERT_WINDOW", "FOREGROUND_SERVICE",
         "FOREGROUND_SERVICE_SPECIAL_USE", "RECEIVE_BOOT_COMPLETED", "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
         "QUERY_ALL_PACKAGES", "VIBRATE", "WAKE_LOCK"]
add = "".join('    <uses-permission android:name="android.permission.%s"/>\n' % x
              for x in perms if ('android.permission.%s"' % x) not in s)
assert "</manifest>" in s and "</application>" in s
s = s.replace("</manifest>", add + "</manifest>")

comp = """
        <service android:name=".MonitorService" android:exported="false" android:foregroundServiceType="specialUse">
            <property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="Personal phone usage monitoring and reminders"/>
        </service>
        <receiver android:name=".BootReceiver" android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.BOOT_COMPLETED"/>
            </intent-filter>
        </receiver>
    """
s = s.replace("</application>", comp + "</application>")
open(p, "w", encoding="utf-8").write(s)
print("manifest patched")
