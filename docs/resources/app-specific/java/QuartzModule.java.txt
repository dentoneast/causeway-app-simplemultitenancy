package domainapp.webapp.quartz;

import java.time.Instant;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.quartz.JobBuilder;
import org.quartz.JobDataMap;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.TriggerBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;

import lombok.extern.log4j.Log4j2;
import domainapp.webapp.quartz.job.SampleJob;

/**
 * Schedules the unattended jobs, one job and one trigger per appspace (plan 4B, J1).
 * <p>
 * The appspaces come from {@code causeway.jobs.appspace-ids}, a comma-separated list of UUIDs. The list is empty by
 * default, and then no job is scheduled. An invalid UUID stops the application at startup.
 */
@Configuration
@ComponentScan
@Log4j2
public class QuartzModule {

    static final int REPEAT_INTERVAL_SECS = 60;
    static final int START_DELAY_SECS = 20;
    static final String APPSPACE_IDS_PROPERTY = "causeway.jobs.appspace-ids";

    private final Scheduler scheduler;
    private final List<UUID> appspaceIds;

    public QuartzModule(
            final Scheduler scheduler,
            final @Value("${" + APPSPACE_IDS_PROPERTY + ":}") String appspaceIds) {
        this.scheduler = scheduler;
        this.appspaceIds = parseAppspaceIds(appspaceIds);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void scheduleSampleJobs() throws SchedulerException {
        if (appspaceIds.isEmpty()) {
            log.info("no appspace is listed in {}; SampleJob is not scheduled", APPSPACE_IDS_PROPERTY);
            return;
        }
        for (var appspaceId : appspaceIds) {
            var name = "sample-" + appspaceId;
            var job = JobBuilder.newJob(SampleJob.class)
                    .withIdentity(name)
                    .usingJobData(new JobDataMap(Map.of(SampleJob.APPSPACE_ID_KEY, appspaceId.toString())))
                    .storeDurably()
                    .build();
            var trigger = TriggerBuilder.newTrigger()
                    .withIdentity(name)
                    .startAt(Date.from(Instant.now().plusSeconds(START_DELAY_SECS)))
                    .withSchedule(SimpleScheduleBuilder.repeatSecondlyForever(REPEAT_INTERVAL_SECS))
                    .build();
            scheduler.scheduleJob(job, trigger);
            log.info("SampleJob scheduled for appspace {}", appspaceId);
        }
    }

    /**
     * @return the distinct appspace UUIDs in the configured list, in order; empty when nothing is configured
     * @throws IllegalArgumentException when an entry is not a UUID
     */
    static List<UUID> parseAppspaceIds(final String configured) {
        if (configured == null || configured.isBlank()) {
            return List.of();
        }
        return Arrays.stream(configured.split(","))
                .map(String::trim)
                .filter(entry -> !entry.isEmpty())
                .map(UUID::fromString)
                .distinct()
                .toList();
    }
}
