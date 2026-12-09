package com.mediastudio.job;

import java.io.IOException;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Runs other jobs one after another from inside a job: logs each step, waits for it and passes cancellation on. */
public final class JobSteps {
    private JobSteps() {
    }

    /**
     * Starts a job, waits until it ends and fails when it fails.
     * @param onStart called with the label before the job starts (e.g. to show the step on the project), may be null
     */
    public static void run(JobService jobs, JobContext ctx, String label, Supplier<Job> start, Consumer<String> onStart)
            throws Exception {
        ctx.log("  ▶ " + label);
        if (onStart != null) onStart.accept(label);
        Job j = start.get();
        long t0 = System.currentTimeMillis();
        while (j.status == Job.Status.RUNNING) {
            if (ctx.cancelled()) {
                jobs.cancel(j.id);
                throw new IOException("Đã huỷ");
            }
            Thread.sleep(2000);
        }
        long sec = (System.currentTimeMillis() - t0) / 1000;
        if (j.status == Job.Status.FAILED) throw new IOException(label + ": " + j.error);
        ctx.log("    ✔ " + label + " (" + (sec / 60) + " phút " + (sec % 60) + " giây)");
    }
}
