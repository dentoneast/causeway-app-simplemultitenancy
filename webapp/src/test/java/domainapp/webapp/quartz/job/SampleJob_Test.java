package domainapp.webapp.quartz.job;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.quartz.JobDataMap;
import org.quartz.JobExecutionException;

class SampleJob_Test {

    private static final UUID APPSPACE = UUID.fromString("76ca6779-40f8-4a9c-8847-ea58a5ad8c70");

    @Test
    void theAppspaceComesFromTheJobData() throws JobExecutionException {
        var data = new JobDataMap();
        data.put(SampleJob.APPSPACE_ID_KEY, " " + APPSPACE + " ");

        assertEquals(APPSPACE, SampleJob.appspaceIdOf(data));
    }

    @Test
    void aJobWithNoAppspaceDoesNotRun() {
        assertThrows(JobExecutionException.class, () -> SampleJob.appspaceIdOf(new JobDataMap()));
    }

    @Test
    void aJobWithANonUuidAppspaceDoesNotRun() {
        var data = new JobDataMap();
        data.put(SampleJob.APPSPACE_ID_KEY, "appspace000");

        assertThrows(JobExecutionException.class, () -> SampleJob.appspaceIdOf(data));
    }
}
