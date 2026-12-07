package org.jenkinsci.plugins.workflow.log;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.Assert.assertTrue;

import hudson.MarkupText;
import hudson.console.ConsoleAnnotator;
import hudson.console.ConsoleAnnotatorFactory;
import java.net.URL;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.sf.json.JSONObject;
import org.htmlunit.HttpMethod;
import org.htmlunit.WebRequest;
import org.htmlunit.WebResponse;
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

    @Test public void progressiveHtmlPassesAnnotatorState() throws Exception {
        WorkflowRun b = build();
        long secondAt = JenkinsRule.getLog(b).indexOf("second");

        String state = progressiveHtml(b, 0, null, false).getResponseHeaderValue("X-ConsoleAnnotator");
        assertThat(state, notNullValue());

        // A later chunk fetched with that state continues the line count rather than starting over.
        assertThat(progressiveHtml(b, secondAt, state, false).getContentAsString(), not(containsString("<i>line 1</i>")));
        assertThat(progressiveHtml(b, secondAt, null, false).getContentAsString(), containsString("<i>line 1</i>"));
    }

    @Test public void streamingProgressiveHtmlPassesAnnotatorState() throws Exception {
        WorkflowRun b = build();
        long secondAt = JenkinsRule.getLog(b).indexOf("second");

        JSONObject meta = JSONObject.fromObject(part(progressiveHtml(b, 0, null, true), "meta"));
        assertTrue("streaming meta carries the console annotator", meta.has("consoleAnnotator"));
        String state = meta.getString("consoleAnnotator");

        assertThat(part(progressiveHtml(b, secondAt, state, true), "text"), not(containsString("<i>line 1</i>")));
        assertThat(part(progressiveHtml(b, secondAt, null, true), "text"), containsString("<i>line 1</i>"));
    }

    private WorkflowRun build() throws Exception {
        WorkflowJob p = r.createProject(WorkflowJob.class, "p");
        p.setDefinition(new CpsFlowDefinition("echo 'first'; echo 'second'", true));
        WorkflowRun b = r.buildAndAssertSuccess(p);
        assertThat(JenkinsRule.getLog(b).indexOf("second"), greaterThan(0));
        return b;
    }

    /** {@code streaming} requests the log the way the console page does: {@code progressive-text.js} asks for {@code multipart/form-data}. */
    private WebResponse progressiveHtml(WorkflowRun b, long start, String state, boolean streaming) throws Exception {
        JenkinsRule.WebClient wc = r.createWebClient();
        WebRequest req = new WebRequest(new URL(r.getURL(), b.getUrl() + "logText/progressiveHtml"), HttpMethod.POST);
        if (streaming) {
            req.setAdditionalHeader("Accept", "multipart/form-data, */*");
        }
        if (state != null) {
            req.setAdditionalHeader("X-ConsoleAnnotator", state);
        }
        req.setRequestParameters(List.of(new NameValuePair("start", Long.toString(start))));
        wc.addCrumb(req);
        return wc.getPage(req).getWebResponse();
    }

    private static String part(WebResponse rsp, String name) {
        Matcher boundary = Pattern.compile("boundary=([^;]+)").matcher(rsp.getResponseHeaderValue("Content-Type"));
        assertTrue("multipart response", boundary.find());
        for (String part : rsp.getContentAsString().split(Pattern.quote("--" + boundary.group(1)))) {
            int body = part.indexOf("\r\n\r\n");
            if (body != -1 && part.substring(0, body).contains("name=" + name)) {
                return part.substring(body + 4);
            }
        }
        throw new AssertionError("no " + name + " part in " + rsp.getContentAsString());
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

    @TestExtension
    public static final class LineCounterFactory extends ConsoleAnnotatorFactory<Object> {
        @Override public ConsoleAnnotator<Object> newInstance(Object context) {
            return new LineCounter();
        }
    }
}
