package domainapp.webapp.quartz.job;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

import jakarta.inject.Inject;

import org.quartz.Job;
import org.quartz.JobDataMap;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import domainapp.modules.simple.dom.so.SimpleObject;
import domainapp.modules.simple.dom.so.SimpleObjects;
import domainapp.webapp.custom.auth.AppspaceJobRunner;

/**
 * Sample unattended job. It runs in exactly one appspace, given by the {@link #APPSPACE_ID_KEY} job data, as the job
 * identity (plan 4B, J1). A job without an appspace, or with an invalid one, does not run: there is no default
 * appspace for jobs.
 */
@Component
@RequiredArgsConstructor(onConstructor_ = {@Inject})
@Log4j2
public class SampleJob implements Job {

    /** The job data key that holds the appspace UUID. */
    public static final String APPSPACE_ID_KEY = "appspaceId";

    static final String NAME = "sample";

    private final AppspaceJobRunner jobRunner;
    private final SimpleObjects simpleObjects;

    @Override
    public void execute(final JobExecutionContext context) throws JobExecutionException {
        var appspaceId = appspaceIdOf(context.getMergedJobDataMap());
        final List<SimpleObject> all;
        try {
            all = all(appspaceId);
        } catch (IllegalStateException refused) {
            throw new JobExecutionException(refused.getMessage(), refused);
        }
        log.info("{} objects in appspace {}", all.size(), appspaceId);
    }

    List<SimpleObject> all(final UUID appspaceId) {
        return jobRunner.runIn(appspaceId, NAME, simpleObjects::listAll)
                .orElse(Collections.<SimpleObject>emptyList());
    }

    /**
     * @return the appspace from the job data
     * @throws JobExecutionException when the appspace is missing or is not a UUID
     */
    static UUID appspaceIdOf(final JobDataMap data) throws JobExecutionException {
        var value = data.getString(APPSPACE_ID_KEY);
        if (value == null || value.isBlank()) {
            throw new JobExecutionException("no appspace configured; a job never runs without one");
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException e) {
            throw new JobExecutionException("invalid appspace id: " + value, e);
        }
    }
}
