package com.example.welfare.observability;

import io.micrometer.core.instrument.Timer;
import org.springframework.batch.core.ChunkListener;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.stereotype.Component;

/** Times each allocation chunk from start to commit (or failure). */
@Component
public class ChunkTimingListener implements ChunkListener {

    private static final String SAMPLE = "welfare.chunk.sample";

    private final WelfareMetrics metrics;

    public ChunkTimingListener(WelfareMetrics metrics) {
        this.metrics = metrics;
    }

    @Override
    public void beforeChunk(ChunkContext context) {
        context.setAttribute(SAMPLE, Timer.start(metrics.registry()));
    }

    @Override
    public void afterChunk(ChunkContext context) {
        stop(context);
    }

    @Override
    public void afterChunkError(ChunkContext context) {
        stop(context);
    }

    private void stop(ChunkContext context) {
        Object sample = context.getAttribute(SAMPLE);
        if (sample instanceof Timer.Sample timerSample) {
            timerSample.stop(metrics.chunkTimer());
            context.removeAttribute(SAMPLE);
        }
    }
}
