# Consumer rules for :mediaslider (added to the host app's R8 configuration).

# MediaSliderView swaps the page transition scroller by reflection (FixedSpeedScroller). Without this R8 renames the
# field and the animation speed setting is silently ignored in release builds.
-keepclassmembers class androidx.viewpager.widget.ViewPager {
    android.widget.Scroller mScroller;
}

# MetaDataConverter writes these classes with Gson, so the JSON field names (align, fontSize, padding, ...) must
# not be obfuscated: MetaDataSerializer reads them back by name.
-keep class nl.giejay.mediaslider.adapter.MetaDataItem { *; }
-keep class * extends nl.giejay.mediaslider.adapter.MetaDataItem { *; }

# NextLib (FFmpeg decoders) is optional: the module can be built with -Pimmichtv.mediaslider.ffmpeg=false, or
# the host can exclude the dependency. AmlogicSafeRenderersFactory then still references the missing classes.
-dontwarn io.github.anilbeesetti.nextlib.**
