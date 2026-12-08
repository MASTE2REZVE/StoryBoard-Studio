#!/usr/bin/env bash
set -euo pipefail
APK="/sdcard/Download/StoryStudio/storyboard_app/dist/StoryBoard.apk"
TMP="/data/local/tmp/StoryBoard.apk"
export RISH_APPLICATION_ID="com.termux"

echo "Installing StoryBoard via Shizuku..."
rish -c "cp '$APK' '$TMP' && chmod 644 '$TMP' && pm install -r '$TMP' && rm -f '$TMP' && appops set com.storystudio.board MANAGE_EXTERNAL_STORAGE allow"
echo "Done! StoryBoard installed and storage access granted."
