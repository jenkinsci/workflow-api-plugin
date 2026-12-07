package org.jenkinsci.plugins.workflow.log;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.assertTrue;

import hudson.MarkupText;
import hudson.console.ConsoleAnnotator;
import hudson.console.ConsoleAnnotatorFactory;
import java.net.URL;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.htmlunit.HttpMethod;
import org.htmlunit.WebRequest;
import org.htmlunit.util.NameValuePair;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.BuildWatcher;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.TestExtension;

public class ConsoleAnnotatorsTest {

    @ClassRule public static BuildWatcher buildWatcher = new BuildWatcher();

    @Rule public JenkinsRule r = new JenkinsRule();

    private static final Pattern STATE = Pattern.compile("\"consoleAnnotator\":\"([^\"]+)\"");

    @Test public void streamingProgressiveHtmlPassesAnnotatorState() throws Exception {
        WorkflowJob p = r.createProject(WorkflowJob.class, "p");
        p.setDefinition(new CpsFlowDefinition("echo 'first'; echo 'second'", true));
        WorkflowRun b = r.buildAndAssertSuccess(p);
        long secondAt = JenkinsRule.getLog(b).indexOf("second");
        assertThat(secondAt, greaterThan(0L));

        Matcher m = STATE.matcher(progressiveHtml(b, 0, null));
        assertTrue("streaming meta carries the console annotator", m.find());
        String state = m.group(1).replace("\\/", "/");

        // A later chunk fetched with that state continues the line count rather than starting over.
        assertThat(progressiveHtml(b, secondAt, state), not(containsString("<i>line 1</i>")));
        assertThat(progressiveHtml(b, secondAt, null), containsString("<i>line 1</i>"));
    }

    private String progressiveHtml(WorkflowRun b, long start, String state) throws Exception {
        JenkinsRule.WebClient wc = r.createWebClient();
        WebRequest req = new WebRequest(new URL(r.getURL(), b.getUrl() + "logText/progressiveHtml"), HttpMethod.POST);
        req.setAdditionalHeader("Accept", "multipart/form-data, */*");
        if (state != null) {
            req.setAdditionalHeader("X-ConsoleAnnotator", state);
        }
        req.setRequestParameters(List.of(new NameValuePair("start", Long.toString(start))));
        wc.addCrumb(req);
        return wc.getPage(req).getWebResponse().getContentAsString();
    }

    /** Numbers every line it sees; the count is the state passed between requests. */
    private static final class LineCounter extends ConsoleAnnotator<Object> {
        private static final long serialVersionUID = 1;
        private int lines;

        @Override public ConsoleAnnotator<Object> annotate(Object context, MarkupText text) {
            text.addMarkup(0, "<i>line " + ++lines + "</i>");
            return this;
        }
    }

    @TestExtension("streamingProgressiveHtmlPassesAnnotatorState")
    public static final class LineCounterFactory extends ConsoleAnnotatorFactory<Object> {
        @Override public ConsoleAnnotator<Object> newInstance(Object context) {
            return new LineCounter();
        }
    }
}
