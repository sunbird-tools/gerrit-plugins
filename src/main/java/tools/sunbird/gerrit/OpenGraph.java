package tools.sunbird.gerrit;

import com.google.common.html.HtmlEscapers;
import com.google.gerrit.extensions.api.GerritApi;
import com.google.gerrit.extensions.client.ListChangesOption;
import com.google.gerrit.extensions.client.ReviewerState;
import com.google.gerrit.extensions.common.AccountInfo;
import com.google.gerrit.extensions.common.AttentionSetInfo;
import com.google.gerrit.extensions.common.ChangeInfo;
import com.google.gerrit.extensions.restapi.RestApiException;
import com.google.gerrit.server.config.CanonicalWebUrl;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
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
                        ListChangesOption.DETAILED_LABELS, ListChangesOption.DETAILED_ACCOUNTS));
        title = "#" + change._number + " \"" + change.subject + "\" by " + nameOf(change.owner);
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
    String status =
        switch (change.status) {
          case MERGED -> "Merged";
          case ABANDONED -> "Abandoned";
          default -> Boolean.TRUE.equals(change.workInProgress) ? "WIP" : "Open";
        };
    List<String> state = new ArrayList<>();
    state.add("**" + status + "** " + ago(change.updated.toInstant()));
    state.add("+" + change.insertions + " -" + change.deletions);
    int comments = change.totalCommentCount == null ? 0 : change.totalCommentCount;
    int unresolved = change.unresolvedCommentCount == null ? 0 : change.unresolvedCommentCount;
    state.add(
        comments
            + (comments == 1 ? " comment" : " comments")
            + (unresolved > 0 ? " (" + unresolved + " unresolved)" : ""));

    List<String> lines = new ArrayList<>();
    lines.add(String.join(" • ", state));

    List<String> tags = new ArrayList<>();
    if (change.topic != null && !change.topic.isEmpty()) {
      tags.add(change.topic);
    }
    if (change.hashtags != null && !change.hashtags.isEmpty()) {
      tags.add(change.hashtags.stream().map(tag -> "#" + tag).collect(Collectors.joining(" ")));
    }
    if (!tags.isEmpty()) {
      lines.add("**Topic:** " + String.join(" • ", tags));
    }

    if (change.attentionSet != null && !change.attentionSet.isEmpty()) {
      Set<Integer> reviewers = new HashSet<>();
      if (change.reviewers != null && change.reviewers.get(ReviewerState.REVIEWER) != null) {
        change.reviewers.get(ReviewerState.REVIEWER).forEach(r -> reviewers.add(r._accountId));
      }
      List<String> waiting = new ArrayList<>();
      for (AttentionSetInfo attention : change.attentionSet.values()) {
        AccountInfo account = attention.account;
        String role =
            account._accountId.equals(change.owner._accountId)
                ? " (owner)"
                : reviewers.contains(account._accountId) ? " (reviewer)" : "";
        waiting.add(nameOf(account) + role);
      }
      lines.add("**Waiting on:** " + String.join(", ", waiting));
    }
    return String.join("\n", lines);
  }

  private static String ago(Instant when) {
    long minutes = Duration.between(when, Instant.now()).toMinutes();
    if (minutes < 1) {
      return "just now";
    } else if (minutes < 60) {
      return minutes + "m ago";
    } else if (minutes < 60 * 24) {
      return minutes / 60 + "h ago";
    } else if (minutes < 60 * 24 * 30) {
      return minutes / (60 * 24) + "d ago";
    }
    return minutes / (60 * 24 * 30) + "mo ago";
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
        + "<meta property=\"og:type\" content=\"rich\">"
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
