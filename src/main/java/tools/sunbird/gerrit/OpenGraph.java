package tools.sunbird.gerrit;

import com.google.common.html.HtmlEscapers;
import com.google.gerrit.extensions.api.GerritApi;
import com.google.gerrit.extensions.client.ListChangesOption;
import com.google.gerrit.extensions.common.AccountInfo;
import com.google.gerrit.extensions.common.ApprovalInfo;
import com.google.gerrit.extensions.common.ChangeInfo;
import com.google.gerrit.extensions.common.LabelInfo;
import com.google.gerrit.extensions.common.RevisionInfo;
import com.google.gerrit.extensions.restapi.RestApiException;
import com.google.gerrit.server.config.CanonicalWebUrl;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

/** Serves link previews of changes to the crawlers that nginx sends here. */
@Singleton
public class OpenGraph extends HttpServlet {
  private static final long serialVersionUID = 1L;
  private static final Pattern CHANGE = Pattern.compile("^/(?:c/(.+?)/\\+/)?(\\d+)(?:/.*)?$");

  private final GerritApi gerritApi;
  private final String webUrl;

  @Inject
  OpenGraph(GerritApi gerritApi, @CanonicalWebUrl String webUrl) {
    this.gerritApi = gerritApi;
    this.webUrl = webUrl;
  }

  @Override
  protected void doGet(HttpServletRequest request, HttpServletResponse response)
      throws IOException {
    String path = request.getPathInfo() == null ? "/" : request.getPathInfo();
    String title = "Sunbird review";
    String description = "Code review for Sunbird";
    String url = webUrl + path.substring(1);
    Matcher matcher = CHANGE.matcher(path);
    if (matcher.matches()) {
      try {
        int number = Integer.parseInt(matcher.group(2));
        ChangeInfo change =
            gerritApi
                .changes()
                .id(number)
                .get(
                    EnumSet.of(
                        ListChangesOption.LABELS,
                        ListChangesOption.CURRENT_REVISION,
                        ListChangesOption.CURRENT_COMMIT,
                        ListChangesOption.DETAILED_ACCOUNTS));
        title = "#" + change._number + " " + change.subject;
        description = describe(change);
        url = webUrl + "c/" + change.project + "/+/" + change._number;
      } catch (RestApiException | NumberFormatException e) {
        // Private and missing changes get the site preview, which tells nothing about them.
      }
    }

    response.setContentType("text/html");
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    response.getWriter().write(page(title, description, url));
  }

  private static String describe(ChangeInfo change) {
    List<String> state = new ArrayList<>();
    state.add(
        switch (change.status) {
          case MERGED -> "Merged";
          case ABANDONED -> "Abandoned";
          default -> Boolean.TRUE.equals(change.workInProgress) ? "WIP" : "Open";
        });
    state.add("+" + change.insertions + " -" + change.deletions);
    RevisionInfo revision =
        change.currentRevision == null ? null : change.revisions.get(change.currentRevision);
    if (revision != null) {
      state.add("patch set " + revision._number);
    }
    if (change.unresolvedCommentCount != null && change.unresolvedCommentCount > 0) {
      state.add(change.unresolvedCommentCount + " unresolved");
    }

    List<String> people = new ArrayList<>();
    people.add("Owner " + nameOf(change.owner));
    if (revision != null && revision.commit != null && revision.commit.committer != null) {
      people.add("Committer " + revision.commit.committer.name);
    }

    List<String> votes = new ArrayList<>();
    if (change.labels != null) {
      for (Map.Entry<String, LabelInfo> label : change.labels.entrySet()) {
        if (label.getValue().all == null) {
          continue;
        }
        for (ApprovalInfo vote : label.getValue().all) {
          if (vote.value != null && vote.value != 0) {
            votes.add(
                label.getKey() + (vote.value > 0 ? "+" : "") + vote.value + " " + nameOf(vote));
          }
        }
      }
    }

    List<String> tags = new ArrayList<>();
    if (change.topic != null && !change.topic.isEmpty()) {
      tags.add(change.topic);
    }
    if (change.hashtags != null) {
      tags.addAll(change.hashtags);
    }

    List<String> lines = new ArrayList<>();
    for (List<String> line : List.of(state, people, votes, tags)) {
      if (!line.isEmpty()) {
        lines.add(String.join(" · ", line));
      }
    }
    return String.join("\n", lines);
  }

  private static String nameOf(AccountInfo account) {
    return account.username != null ? account.username : account.name;
  }

  private static String page(String title, String description, String url) {
    var escape = HtmlEscapers.htmlEscaper();
    String t = escape.escape(title);
    String d = escape.escape(description);
    String u = escape.escape(url);
    return "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
        + "<title>"
        + t
        + "</title>"
        + "<meta name=\"description\" content=\""
        + d
        + "\">"
        + "<meta name=\"theme-color\" content=\"#4c8bf5\">"
        + "<meta property=\"og:site_name\" content=\"Sunbird review\">"
        + "<meta property=\"og:type\" content=\"website\">"
        + "<meta property=\"og:title\" content=\""
        + t
        + "\">"
        + "<meta property=\"og:description\" content=\""
        + d
        + "\">"
        + "<meta property=\"og:url\" content=\""
        + u
        + "\">"
        + "<meta name=\"twitter:card\" content=\"summary\">"
        + "</head><body><a href=\""
        + u
        + "\">"
        + t
        + "</a></body></html>";
  }
}
