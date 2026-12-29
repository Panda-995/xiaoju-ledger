package app.homeledger;

import android.app.job.*;
import android.os.*;
import java.util.concurrent.*;

public final class DavJob extends JobService {
  final ExecutorService worker = Executors.newSingleThreadExecutor();
  final ConcurrentMap<Integer, JobParameters> running = new ConcurrentHashMap<>();

  @Override
  public boolean onStartJob(JobParameters params) {
    int id = params.getJobId();
    running.put(id, params);
    worker.execute(
        () -> {
          boolean retry = true;
          try {
            if (running.get(id) == params) {
              Profiles db = new Profiles(getApplicationContext());
              try {
                retry =
                    db.queue.run(
                        id == DavQueue.FREE,
                        () -> running.get(id) != params || DavQueue.visible.get() > 0);
              } finally {
                db.db.close();
              }
            }
          } catch (RuntimeException ignored) {
            retry = true;
          }
          final boolean reschedule = retry;
          new Handler(Looper.getMainLooper())
              .post(
                  () -> {
                    if (running.remove(id, params)) jobFinished(params, reschedule);
                  });
        });
    return true;
  }

  @Override
  public boolean onStopJob(JobParameters params) {
    running.remove(params.getJobId(), params);
    return true;
  }

  @Override
  public void onDestroy() {
    running.clear();
    worker.shutdownNow();
    super.onDestroy();
  }
}
