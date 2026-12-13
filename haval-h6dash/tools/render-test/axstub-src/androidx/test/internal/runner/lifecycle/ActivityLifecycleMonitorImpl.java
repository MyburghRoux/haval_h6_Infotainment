package androidx.test.internal.runner.lifecycle; import androidx.test.runner.lifecycle.*; import java.util.*; import android.app.Activity;
public final class ActivityLifecycleMonitorImpl implements ActivityLifecycleMonitor {
 final Map<Activity,Stage> st=new WeakHashMap<>(); final List<ActivityLifecycleCallback> cb=new ArrayList<>();
 public ActivityLifecycleMonitorImpl(){}
 public void addLifecycleCallback(ActivityLifecycleCallback c){cb.add(c);} public void removeLifecycleCallback(ActivityLifecycleCallback c){cb.remove(c);}
 public Stage getLifecycleStageOf(Activity a){ return st.get(a);} 
 public Collection<Activity> getActivitiesInStage(Stage s){ List<Activity> r=new ArrayList<>(); for(Map.Entry<Activity,Stage> e: st.entrySet()) if(e.getValue()==s) r.add(e.getKey()); return r; }
 public void signalLifecycleChange(Stage s, Activity a){ st.put(a,s); for(ActivityLifecycleCallback c: new ArrayList<>(cb)) c.onActivityLifecycleChanged(a,s); }
}
