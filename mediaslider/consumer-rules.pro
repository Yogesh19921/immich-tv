# Consumer rules for :mediaslider (added to the host app's R8 configuration).

# NextLib (FFmpeg decoders) is optional: the module can be built with -Pimmichtv.mediaslider.ffmpeg=false, or
# the host can exclude the dependency. AmlogicSafeRenderersFactory then still references the missing classes.
-dontwarn io.github.anilbeesetti.nextlib.**
