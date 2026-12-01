#!/usr/bin/env bash
# For developers: builds the ready-to-use Linux app.
#   ./release.sh
# Result (Java included in both):
#   dist/kiwi-chat_1.0_<cpu>.deb   installer for Ubuntu / Debian; adds KIWI to the app menu
#   dist/kiwi-linux.tar.gz         portable folder; the user unpacks it and runs ./kiwi
set -euo pipefail
cd "$(dirname "$(readlink -f "$0")")"

./gradlew clean installDist --quiet --console=plain

# The JavaFX jars go in their own folder, because Java must load them as modules.
rm -rf build/package dist/kiwi dist/kiwi-linux.tar.gz dist/*.deb
mkdir -p build/package/input/javafx dist
cp build/install/KIWI.chat/lib/*.jar build/package/input/
mv build/package/input/javafx-*.jar build/package/input/javafx/

jpackage --type app-image --name kiwi --app-version 1.0 \
    --input build/package/input \
    --main-jar KIWI.chat-ALPHA.jar --main-class com.vgu.client.Main \
    --icon src/main/resources/com/vgu/client/ui/assets/icon/icon.png \
    --java-options '--module-path' --java-options '$APPDIR/javafx' \
    --java-options '--add-modules=javafx.controls,javafx.fxml' \
    --java-options '--enable-native-access=ALL-UNNAMED,javafx.graphics' \
    --java-options '-Xmx512m' \
    --dest dist

# The installer is made from the folder above, so both contain exactly the same app.
jpackage --type deb --app-image dist/kiwi --name kiwi --app-version 1.0 \
    --linux-package-name kiwi-chat --linux-shortcut --linux-menu-group Network \
    --description 'KIWI end-to-end encrypted chat' \
    --dest dist

# So the user can simply type ./kiwi in the folder.
ln -s bin/kiwi dist/kiwi/kiwi
tar -czf dist/kiwi-linux.tar.gz -C dist kiwi
echo "Done:"; ls -1 dist/*.deb dist/kiwi-linux.tar.gz
