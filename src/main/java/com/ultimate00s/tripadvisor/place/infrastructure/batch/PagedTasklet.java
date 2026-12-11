package com.ultimate00s.tripadvisor.place.infrastructure.batch;

import com.ultimate00s.tripadvisor.place.infrastructure.external.TourPage;
import java.util.List;
import java.util.function.Function;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;

/**
 * TourAPI 목록 여러 개를 차례로 페이지 순회한다. 한 번의 호출이 한 페이지 (받기 + 저장) 이고 한 트랜잭션으로 커밋된다.
 * 순회 위치는 step 의 ExecutionContext 에 둔다 (tasklet 빈은 실행 사이에 공유된다).
 */
final class PagedTasklet implements Tasklet {

    /** 한 페이지를 받아 저장하고 그 페이지를 돌려준다. */
    interface PageLoader {
        TourPage<?> load(int pageNo);
    }

    private static final String SOURCE = "source";
    private static final String PAGE = "page";
    private static final String RECEIVED = "received";

    private final Function<JobParameters, List<PageLoader>> sources;

    PagedTasklet(Function<JobParameters, List<PageLoader>> sources) {
        this.sources = sources;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
        List<PageLoader> loaders = sources.apply(contribution.getStepExecution().getJobParameters());
        ExecutionContext context = contribution.getStepExecution().getExecutionContext();
        int source = context.getInt(SOURCE, 0);
        if (source >= loaders.size()) {
            return RepeatStatus.FINISHED;
        }
        int page = context.getInt(PAGE, 1);
        long received = context.getLong(RECEIVED, 0);

        TourPage<?> result = loaders.get(source).load(page);
        contribution.incrementWriteCount(result.items().size());
        contribution.incrementProcessSkipCount(result.skipped());
        received += result.received();
        // numOfRows 를 서버가 줄여 보내도 맞도록 페이지 크기가 아니라 누적 건수로 끝을 판단한다.
        if (result.received() == 0 || received >= result.totalCount()) {
            source++;
            page = 1;
            received = 0;
        } else {
            page++;
        }
        context.putInt(SOURCE, source);
        context.putInt(PAGE, page);
        context.putLong(RECEIVED, received);
        return source < loaders.size() ? RepeatStatus.CONTINUABLE : RepeatStatus.FINISHED;
    }
}
