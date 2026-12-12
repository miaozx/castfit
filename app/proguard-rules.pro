# Keep jUPnP annotation-driven service classes/actions discoverable by reflection.
-keep class org.jupnp.** { *; }
-keep class org.eclipse.jetty.** { *; }
-keep class javax.servlet.** { *; }
-dontwarn org.eclipse.jetty.**
-dontwarn javax.servlet.**
-dontwarn org.slf4j.**
