# Keep class and method names: readable stack traces matter more than the last few KB in a sideloaded app.
-dontobfuscate

# Started by name from adb (KeyHelper).
-keep class io.github.maxhayim.webmote.KeyHelper { public static void main(java.lang.String[]); }
