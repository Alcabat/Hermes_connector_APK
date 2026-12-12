-keep class com.wireguard.** { *; }

# Glance associe chaque récepteur de widget au nom de sa classe GlanceAppWidget : ce nom doit
# rester stable d'une version à l'autre, sinon un widget peut s'afficher avec la mauvaise vue.
-keepnames class * extends androidx.glance.appwidget.GlanceAppWidget
-keepnames class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver

# Glance instancie les actions des widgets par réflexion (constructeur sans argument) : R8 en mode
# complet le supprimerait, et le bouton ↻ ne ferait alors rien.
-keep class * extends androidx.glance.appwidget.action.ActionCallback { <init>(); *; }
