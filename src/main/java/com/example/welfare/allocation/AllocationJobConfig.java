package com.example.welfare.allocation;

import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import com.example.welfare.observability.ChunkTimingListener;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.ItemWriter;
import org.springframework.batch.item.database.JdbcPagingItemReader;
import org.springframework.batch.item.database.Order;
import org.springframework.batch.item.database.builder.JdbcPagingItemReaderBuilder;
import org.springframework.batch.item.database.support.PostgresPagingQueryProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * One Spring Batch job per allocation batch (job parameter {@code batchId}).
 *
 * <p>The reader pages through PENDING lines by line number (keyset paging, so lines that change status
 * behind it are never skipped). Each chunk is one database transaction: the ledger postings, usage totals
 * and line statuses commit together or not at all. If the job fails, running it again with the same
 * batchId restarts the same job instance after the last committed chunk.
 */
@Configuration(proxyBeanMethods = false)
public class AllocationJobConfig {

    public static final String JOB_NAME = "allocationJob";

    @Bean
    Job allocationJob(JobRepository jobRepository, Step allocationStep) {
        return new JobBuilder(JOB_NAME, jobRepository).start(allocationStep).build();
    }

    @Bean
    Step allocationStep(JobRepository jobRepository, PlatformTransactionManager transactionManager,
                        JdbcPagingItemReader<AllocationBatchRepository.PendingLine> pendingLineReader,
                        ItemWriter<AllocationBatchRepository.PendingLine> allocationWriter,
                        ChunkTimingListener chunkTimingListener,
                        @Value("${welfare.allocation.chunk-size:500}") int chunkSize) {
        return new StepBuilder("allocationStep", jobRepository)
                .<AllocationBatchRepository.PendingLine, AllocationBatchRepository.PendingLine>chunk(chunkSize,
                        transactionManager)
                .reader(pendingLineReader)
                .writer(allocationWriter)
                .listener(chunkTimingListener)
                .faultTolerant()
                .retry(OptimisticLockingFailureException.class)
                .retryLimit(3)
                .build();
    }

    @Bean
    @StepScope
    JdbcPagingItemReader<AllocationBatchRepository.PendingLine> pendingLineReader(
            DataSource dataSource,
            @Value("#{jobParameters['batchId']}") String batchId,
            @Value("${welfare.allocation.chunk-size:500}") int chunkSize) {
        PostgresPagingQueryProvider query = new PostgresPagingQueryProvider();
        query.setSelectClause("""
                l.batch_id, b.employer_id, b.rule_version, b.shadow_rollout_id, b.shadow_version,
                l.line_no, l.employee_id, l.category, l.amount_minor""");
        query.setFromClause("allocation_lines l join allocation_batches b on b.batch_id = l.batch_id");
        query.setWhereClause("l.batch_id = :batchId and l.status = 'PENDING'");
        query.setSortKeys(Map.of("line_no", Order.ASCENDING));
        return new JdbcPagingItemReaderBuilder<AllocationBatchRepository.PendingLine>()
                .name("pendingLineReader")
                .dataSource(dataSource)
                .queryProvider(query)
                .parameterValues(Map.of("batchId", batchId))
                .pageSize(chunkSize)
                .rowMapper((rs, n) -> new AllocationBatchRepository.PendingLine(
                        rs.getString("batch_id"), rs.getObject("employer_id", UUID.class),
                        rs.getInt("rule_version"), (Integer) rs.getObject("shadow_rollout_id"),
                        (Integer) rs.getObject("shadow_version"), rs.getInt("line_no"),
                        rs.getObject("employee_id", UUID.class), BenefitCategory.valueOf(rs.getString("category")),
                        rs.getLong("amount_minor")))
                .build();
    }

    @Bean
    ItemWriter<AllocationBatchRepository.PendingLine> allocationWriter(AllocationLineHandler handler) {
        return chunk -> chunk.forEach(handler::apply);
    }
}
