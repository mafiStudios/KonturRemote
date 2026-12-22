package local.kontur.remote;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.widget.RemoteViews;

/** A passive preview of confirmed app state. No second DSP session is created. */
public final class RemoteWidget extends AppWidgetProvider {
 static final String OPEN_REMOTE="local.kontur.remote.OPEN_REMOTE";
 private static final String PREFS="widget-state";
 static boolean hasWidgets(Context context){return AppWidgetManager.getInstance(context).getAppWidgetIds(new ComponentName(context,RemoteWidget.class)).length!=0;}
 static void publish(Context context,String model,String preset,String volumes){
  SharedPreferences prefs=context.getSharedPreferences(PREFS,Context.MODE_PRIVATE);
  if(model.equals(prefs.getString("model",""))&&preset.equals(prefs.getString("preset",""))&&volumes.equals(prefs.getString("volumes","")))return;
  prefs.edit().putString("model",model).putString("preset",preset).putString("volumes",volumes).apply();
  update(context,AppWidgetManager.getInstance(context),AppWidgetManager.getInstance(context).getAppWidgetIds(new ComponentName(context,RemoteWidget.class)));
 }
 @Override public void onUpdate(Context context,AppWidgetManager manager,int[] ids){update(context,manager,ids);}
 private static void update(Context context,AppWidgetManager manager,int[] ids){
  SharedPreferences prefs=context.getSharedPreferences(PREFS,Context.MODE_PRIVATE);
  for(int id:ids){
   RemoteViews views=new RemoteViews(context.getPackageName(),R.layout.remote_widget);
   views.setTextViewText(R.id.widget_model,prefs.getString("model","Kontur Remote"));
   views.setTextViewText(R.id.widget_preset,prefs.getString("preset","Нет данных"));
   views.setTextViewText(R.id.widget_volume,prefs.getString("volumes","Громкость — · Саб —"));
   Intent intent=new Intent(context,MainActivity.class).setAction(OPEN_REMOTE).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
   views.setOnClickPendingIntent(R.id.widget_open,PendingIntent.getActivity(context,id,intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE));
   manager.updateAppWidget(id,views);
  }
 }
}
