# Building Hitomi 2.1.0

The combined work is distributed under the GNU General Public License,
version 3. Individual components retain their copyright and license notices.
This release incorporates changes through December 2026.

Use JDK 21, Android SDK Platform 37, Build Tools 37.0.0,
NDK 27.2.12479018, and CMake 3.22.1. Configure the Android SDK location
through the Android environment or a local.properties file.
The included wrapper selects Gradle 9.5.0.

Build the ARM64 release with the Gradle wrapper and the task
:app:assembleAppReleaseRelease. On Windows, use gradlew.bat.
The APK is generated in app/build/outputs/apk/appRelease/release.
Use your own signing key to install a locally built release.

The Gradle files pin library versions. Source for the native archive extraction
library is available at its exact dependency revision.
https://github.com/xiaojieonly/a7zip_XJ/tree/80688c7c56caace888d5c4748821e1c95938c9a2
