package com.edupoliglota.central;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** As verificações com a central fechada. */
public final class Tarefas extends JobService {
    @Override public boolean onStartJob(final JobParameters p) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Central.get(Tarefas.this).executarTarefa(p.getJobId());
                } finally {
                    jobFinished(p, false);
                }
            }
        }).start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters p) {
        if (p.getJobId() == 2) Central.get(this).pararTarefa();
        return false;
    }
}
