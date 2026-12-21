# Embedded runtime build blocker (2026-12-19)

The current APK is `com.forge.ai`, targets SDK 35, and supports ARM64. Its private
files directory is obtained from `Context.filesDir`; for the primary Android user
it is normally `/data/user/0/com.forge.ai/files` (equivalent to the app's
`/data/data/com.forge.ai/files` view). This path must be discovered at runtime.

Termux's bootstrap and packages are built for its own app prefix. Copying the
published bootstrap into ForgeAI would retain incompatible absolute paths and
linker paths. The locally installed `proot` is also unsuitable: its ELF RUNPATH
is `/data/data/ai.antigem/files/usr/lib` and it needs `libtalloc.so.2` and
`libandroid-shmem.so`. It belongs to a different application.

Android 10+ forbids `execve()` from writable app data for apps targeting API 29+.
ForgeAI targets 35. Therefore merely downloading, hashing, extracting, and
chmod-ing Termux packages or an Ubuntu rootfs cannot make either executable.
Bundling a native `proot` in the APK's native library directory may permit
launching that host binary, but does not establish that Ubuntu guest ELF files
in writable app data can execute. A guest loader that obeys Android's code
loading rules is required and must be verified on actual SDK 35 devices. The
project's Android SDK currently has no NDK, so this native component cannot be
built in the present environment.

## Reproducible development procedure

1. Install an Android NDK with `sdkmanager --install "ndk;<pinned-version>"`
   on an Android SDK host. Record the NDK revision in the project.
2. Pin the Termux app, packages, and `termux/proot` source commits. Read their
   licenses and retain copyright notices. Build for `aarch64` with the app
   package and prefix set to `com.forge.ai` and the actual private data path;
   inspect every ELF `RUNPATH`, interpreter, shebang, and compiled prefix.
3. Build and package the native host loader and all of its dependent libraries
   as `arm64-v8a` JNI libraries in the APK, with `extractNativeLibs` behavior
   checked on the target device. Do not execute copies in `filesDir`.
4. Implement and test an Android compliant guest ELF loader for Ubuntu programs
   stored in the writable rootfs. If the chosen PRoot implementation still calls
   `execve()` on those files, this architecture cannot satisfy SDK 35 and must
   be replaced before continuing.
5. Pin an official Ubuntu ARM64 rootfs release and its published SHA-256 in a
   versioned manifest. Download to a staging file, verify the digest before
   extraction, reject absolute paths and traversal, preserve links safely, and
   atomically promote a fully verified installation. Retain its package licenses.
6. From that loader, verify `/bin/sh`, `apt`, and `dpkg` on a real SDK 35 ARM64
   device. Only then connect PTY sessions, startup recovery, and setup progress.

Build verification cannot substitute for step 6. No runtime payload is shipped
in the current APK, and the setup screen reports this rather than claiming an
installation succeeded.

Sources: [Termux installer](https://github.com/termux/termux-app/blob/master/app/src/main/java/com/termux/app/TermuxInstaller.java),
[Termux build system](https://github.com/termux/termux-packages),
[Termux execution environment](https://github.com/termux/termux-packages/wiki/Termux-execution-environment),
[Android 10 execution behavior](https://developer.android.com/about/versions/10/behavior-changes-10#execute-permission).
