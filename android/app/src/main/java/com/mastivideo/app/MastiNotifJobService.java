package com.mastivideo.app;

import android.app.job.JobParameters;
import android.app.job.JobService;

public class MastiNotifJobService extends JobService {
    @Override
    public boolean onStartJob(final JobParameters params) {
        if (!MastiNotifHelper.hasActiveAccount(getApplicationContext())) {
            return false;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    MastiNotifHelper.pollNow(getApplicationContext());
                } finally {
                    try {
                        MastiNotifHelper.scheduleBackgroundPolling(getApplicationContext());
                    } catch (Exception ignored) {}
                    try {
                        jobFinished(params, false);
                    } catch (Exception ignored) {}
                }
            }
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }
}
