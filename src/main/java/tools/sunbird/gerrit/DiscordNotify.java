package tools.sunbird.gerrit;

import com.google.gerrit.common.Nullable;
import com.google.gerrit.entities.Account;
import com.google.gerrit.extensions.annotations.PluginName;
import com.google.gerrit.extensions.api.GerritApi;
import com.google.gerrit.extensions.client.ChangeKind;
import com.google.gerrit.extensions.common.AccountInfo;
import com.google.gerrit.extensions.common.ApprovalInfo;
import com.google.gerrit.extensions.common.ChangeInfo;
import com.google.gerrit.extensions.common.CommitInfo;
import com.google.gerrit.extensions.events.ChangeAbandonedListener;
import com.google.gerrit.extensions.events.ChangeMergedListener;
import com.google.gerrit.extensions.events.CommentAddedListener;
import com.google.gerrit.extensions.events.RevisionCreatedListener;
import com.google.gerrit.extensions.events.WorkInProgressStateChangedListener;
import com.google.gerrit.extensions.restapi.RestApiException;
import com.google.gerrit.server.account.ServiceUserClassifier;
import com.google.gerrit.server.config.CanonicalWebUrl;
import com.google.gerrit.server.config.PluginConfigFactory;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Posts new changes, human reviews, merges and abandons to a Discord webhook, like GitHub's. */
@Singleton
public class DiscordNotify
    implements RevisionCreatedListener,
        WorkInProgressStateChangedListener,
        CommentAddedListener,
        ChangeMergedListener,
        ChangeAbandonedListener {
  private static final Logger LOG = LoggerFactory.getLogger(DiscordNotify.class);
  private static final String CODE_REVIEW = "Code-Review";
  // Gerrit ends a review's message with the number of inline comments it published.
  private static final Pattern INLINE_COMMENTS = Pattern.compile("\\((\\d+) comments?\\)");
  private static final Pattern PATCH_SET_LINE =
      Pattern.compile("^Patch Set \\d+:.*$\\n*", Pattern.MULTILINE);
  private static final Pattern TRAILER = Pattern.compile("^[A-Za-z-]+: .*$");
  // The github plugin sets this topic on changes it imports from pull requests.
  private static final Pattern PULL_REQUEST_TOPIC = Pattern.compile("^GitHub #(\\d+)$");
  private static final int DESCRIPTION_LIMIT = 500;
  private static final String PULL_REQUEST_CLOSED = "GitHub Pull Request closed";
  private static final int NEW = 0x2cbe4e;
  private static final int APPROVED = 0x2cbe4e;
  private static final int RECOMMENDED = 0x85e89d;
  private static final int COMMENTED = 0x6e7681;
  private static final int DISLIKED = 0xf66a0a;
  private static final int REJECTED = 0xd73a49;
  private static final int MERGED = 0x6f42c1;
  private static final int ABANDONED = 0x6e7681;

  private final HttpClient http = HttpClient.newHttpClient();
  private final ServiceUserClassifier serviceUsers;
  private final GerritApi gerritApi;
  private final String webUrl;
  private final String webhook;

  @Inject
  DiscordNotify(
      ServiceUserClassifier serviceUsers,
      GerritApi gerritApi,
      @CanonicalWebUrl String webUrl,
      PluginConfigFactory configs,
      @PluginName String pluginName) {
    this.serviceUsers = serviceUsers;
    this.gerritApi = gerritApi;
    this.webUrl = webUrl;
    this.webhook = configs.getFromGerritConfig(pluginName, true).getString("discordWebhook");
  }

  @Override
  public void onRevisionCreated(RevisionCreatedListener.Event event) {
    ChangeInfo change = event.getChange();
    int patchSet = event.getRevision()._number;
    ChangeKind kind = event.getRevision().kind;
    if (Boolean.TRUE.equals(change.workInProgress)) {
      return;
    }
    if (patchSet == 1) {
      post(
          change,
          change.owner,
          "Change opened",
          describe(change, patchSet, change.owner, true),
          NEW);
    } else if (kind != ChangeKind.TRIVIAL_REBASE
        && kind != ChangeKind.NO_CHANGE
        && kind != ChangeKind.NO_CODE_CHANGE) {
      // The github plugin uploads the patch sets of pull requests as itself.
      AccountInfo uploader =
          isBot(event.getRevision().uploader) ? change.owner : event.getRevision().uploader;
      post(
          change,
          uploader,
          "Patch set " + patchSet,
          describe(change, patchSet, uploader, false),
          NEW);
    }
  }

  @Override
  public void onWorkInProgressStateChanged(WorkInProgressStateChangedListener.Event event) {
    ChangeInfo change = event.getChange();
    if (!Boolean.TRUE.equals(change.workInProgress)) {
      post(
          change,
          change.owner,
          "Change ready for review",
          describe(change, change.currentRevisionNumber, change.owner, true),
          NEW);
    }
  }

  @Override
  public void onCommentAdded(CommentAddedListener.Event event) {
    AccountInfo who = event.getWho();
    ChangeInfo change = event.getChange();
    if (isBot(who) || isOwner(change, who)) {
      return;
    }
    String message = event.getComment() == null ? "" : event.getComment();
    Integer vote = changedVote(event.getOldApprovals(), event.getApprovals());
    Matcher inline = INLINE_COMMENTS.matcher(message);
    int comments = inline.find() ? Integer.parseInt(inline.group(1)) : 0;
    if ((vote == null || vote == 0) && comments == 0) {
      return;
    }

    String title =
        vote != null && vote != 0
            ? String.format("Reviewed %s %+d", CODE_REVIEW, vote)
            : "Reviewed";
    List<String> lines = new ArrayList<>();
    String text =
        INLINE_COMMENTS
            .matcher(PATCH_SET_LINE.matcher(message).replaceAll(""))
            .replaceAll("")
            .strip();
    if (!text.isEmpty()) {
      lines.add(quote(text));
    }
    if (comments > 0) {
      lines.add(
          String.format(
              "[%d %s](%s)", comments, comments == 1 ? "comment" : "comments", changeUrl(change)));
    }
    String reviewed = describe(change, event.getRevision()._number, change.owner, false);
    if (!reviewed.isEmpty()) {
      lines.add(reviewed);
    }
    post(change, who, title, String.join("\n", lines), colorOf(vote));
  }

  @Override
  public void onChangeMerged(ChangeMergedListener.Event event) {
    ChangeInfo change = event.getChange();
    String sha = event.getNewRevisionId();
    AccountInfo submitter = event.getWho();
    String by =
        isBot(submitter)
            ? "auto-submitted"
            : "merged by " + linkOf(submitter);
    String body = String.format("Into `%s`, %s", change.branch, by);
    if (sha != null) {
      String link =
          String.format(
              "[`%s`](https://github.com/%s/commit/%s)", shortSha(sha), change.project, sha);
      body = commitLine(link, change.subject, change.owner) + "\n" + body;
    }
    post(change, change.owner, "Change merged", body, MERGED);
  }

  @Override
  public void onChangeAbandoned(ChangeAbandonedListener.Event event) {
    AccountInfo who = event.getWho();
    String reason = event.getReason() == null ? "" : event.getReason().strip();
    // The github plugin abandons the change of a closed pull request in its author's name, and
    // GitHub posts the close itself.
    if (isBot(who) || reason.equals(PULL_REQUEST_CLOSED)) {
      return;
    }
    String by = "abandoned by " + linkOf(who);
    post(
        event.getChange(),
        event.getChange().owner,
        "Change abandoned",
        reason.isEmpty() ? by : quote(reason) + "\n" + by,
        ABANDONED);
  }

  private static int colorOf(@Nullable Integer vote) {
    if (vote == null || vote == 0) {
      return COMMENTED;
    }
    return switch (vote) {
      case 2 -> APPROVED;
      case 1 -> RECOMMENDED;
      case -1 -> DISLIKED;
      default -> vote > 0 ? APPROVED : REJECTED;
    };
  }

  /** Returns the Code-Review vote a review set, or null if it left the vote unchanged. */
  @Nullable
  private static Integer changedVote(
      @Nullable Map<String, ApprovalInfo> oldApprovals,
      @Nullable Map<String, ApprovalInfo> approvals) {
    ApprovalInfo old = oldApprovals == null ? null : oldApprovals.get(CODE_REVIEW);
    if (old == null || old.value == null || approvals == null) {
      return null;
    }
    ApprovalInfo vote = approvals.get(CODE_REVIEW);
    return vote == null || vote.value == null ? 0 : vote.value;
  }

  /**
   * Returns the linked commit of a patch set, as GitHub lists pushed commits, after the body of its
   * commit message without trailers if asked.
   */
  private String describe(
      ChangeInfo change,
      @Nullable Integer patchSet,
      AccountInfo uploader,
      boolean withBody) {
    if (patchSet == null) {
      return "";
    }
    CommitInfo commit;
    try {
      commit = gerritApi.changes().id(change._number).revision(patchSet).commit(false);
    } catch (RestApiException e) {
      LOG.warn("Cannot read the commit of change {}", change._number, e);
      return "";
    }
    String link =
        String.format(
            "[`%s`](%splugins/gitiles/%s/+/%s%%5E%%21/)",
            shortSha(commit.commit),
            webUrl,
            change.project,
            commit.commit);
    String line = commitLine(link, commit.subject, uploader);
    String body = withBody ? bodyOf(commit.message) : "";
    return body.isEmpty() ? line : body + "\n\n" + line;
  }

  /** Returns the line that every card lists a commit with, as GitHub lists pushed commits. */
  private static String commitLine(String link, String subject, AccountInfo author) {
    return String.format("%s %s - %s", link, truncate(subject, 60), linkOf(author));
  }

  private static String shortSha(String sha) {
    return sha.substring(0, Math.min(7, sha.length()));
  }

  /** Returns a commit message without its subject and trailers. */
  private static String bodyOf(String message) {
    if (message == null) {
      return "";
    }
    List<String> lines = message.lines().skip(1).collect(Collectors.toList());
    while (!lines.isEmpty()
        && (lines.getLast().isBlank() || TRAILER.matcher(lines.getLast()).matches())) {
      lines.removeLast();
    }
    return String.join("\n", lines).strip();
  }

  private static String quote(String text) {
    return text.lines().map(line -> "> " + line).collect(Collectors.joining("\n"));
  }

  private boolean isBot(@Nullable AccountInfo account) {
    return account == null
        || account._accountId == null
        || serviceUsers.isServiceUser(Account.id(account._accountId));
  }

  private static boolean isOwner(ChangeInfo change, AccountInfo account) {
    return change.owner != null && account._accountId.equals(change.owner._accountId);
  }

  private static String linkOf(AccountInfo account) {
    return account.username != null
        ? String.format("[%1$s](https://github.com/%1$s)", account.username)
        : account.name;
  }

  private String changeUrl(ChangeInfo change) {
    return webUrl + "c/" + change.project + "/+/" + change._number;
  }

  private static String truncate(String text, int limit) {
    return text.length() <= limit ? text : text.substring(0, limit - 1) + "…";
  }

  private void post(
      ChangeInfo change, @Nullable AccountInfo who, String action, String body, int color) {
    if (webhook == null || webhook.isEmpty() || Boolean.TRUE.equals(change.isPrivate)) {
      return;
    }
    JsonObject author = new JsonObject();
    // Gerrit usernames are GitHub logins, since everyone signs in through GitHub.
    if (who != null && who.username != null) {
      author.addProperty("name", who.username);
      author.addProperty("url", "https://github.com/" + who.username);
      author.addProperty("icon_url", "https://github.com/" + who.username + ".png");
    } else {
      author.addProperty("name", who != null && who.name != null ? who.name : "Gerrit");
    }

    List<String> lines = new ArrayList<>();
    if (!body.isEmpty()) {
      lines.add(body);
    }
    Matcher pullRequest = PULL_REQUEST_TOPIC.matcher(change.topic == null ? "" : change.topic);
    if (pullRequest.matches()) {
      lines.add(
          String.format(
              "[GitHub #%s](https://github.com/%s/pull/%s)",
              pullRequest.group(1), change.project, pullRequest.group(1)));
    }

    JsonObject embed = new JsonObject();
    embed.add("author", author);
    embed.addProperty(
        "title",
        truncate(
            String.format(
                "[%s] %s: #%d %s", change.project, action, change._number, change.subject),
            256));
    embed.addProperty("url", changeUrl(change));
    embed.addProperty("description", truncate(String.join("\n\n", lines), DESCRIPTION_LIMIT));
    embed.addProperty("color", color);
    embed.addProperty("timestamp", Instant.now().toString());
    JsonArray embeds = new JsonArray();
    embeds.add(embed);
    JsonObject payload = new JsonObject();
    payload.addProperty("username", "Gerrit");
    payload.addProperty("avatar_url", webUrl + "plugins/sunbird/static/gerrit.png");
    payload.add("embeds", embeds);
    payload.add("allowed_mentions", new JsonObject());

    HttpRequest request =
        HttpRequest.newBuilder(URI.create(webhook))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(payload.toString()))
            .build();
    http.sendAsync(request, HttpResponse.BodyHandlers.discarding())
        .whenComplete(
            (response, error) -> {
              if (error != null) {
                LOG.warn("Cannot post change {} to Discord", change._number, error);
              } else if (response.statusCode() >= 300) {
                LOG.warn(
                    "Discord answered {} for change {}", response.statusCode(), change._number);
              }
            });
  }
}
