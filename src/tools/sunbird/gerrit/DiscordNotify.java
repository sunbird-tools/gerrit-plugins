package tools.sunbird.gerrit;

import com.google.gerrit.common.Nullable;
import com.google.gerrit.entities.Account;
import com.google.gerrit.extensions.annotations.PluginName;
import com.google.gerrit.extensions.common.AccountInfo;
import com.google.gerrit.extensions.common.ApprovalInfo;
import com.google.gerrit.extensions.common.ChangeInfo;
import com.google.gerrit.extensions.events.ChangeMergedListener;
import com.google.gerrit.extensions.events.CommentAddedListener;
import com.google.gerrit.extensions.events.RevisionCreatedListener;
import com.google.gerrit.extensions.events.WorkInProgressStateChangedListener;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Posts new changes, human reviews and merges to a Discord webhook. */
@Singleton
public class DiscordNotify
    implements RevisionCreatedListener,
        WorkInProgressStateChangedListener,
        CommentAddedListener,
        ChangeMergedListener {
  private static final Logger LOG = LoggerFactory.getLogger(DiscordNotify.class);
  private static final String CODE_REVIEW = "Code-Review";
  // Gerrit ends a review's message with the number of inline comments it published.
  private static final Pattern INLINE_COMMENTS = Pattern.compile("\\((\\d+) comments?\\)\\s*$");
  private static final int NEW = 0x5865f2;
  private static final int REVIEWED = 0xfee75c;
  private static final int MERGED = 0x57f287;

  private final HttpClient http = HttpClient.newHttpClient();
  private final ServiceUserClassifier serviceUsers;
  private final String webUrl;
  private final String webhook;

  @Inject
  DiscordNotify(
      ServiceUserClassifier serviceUsers,
      @CanonicalWebUrl String webUrl,
      PluginConfigFactory configs,
      @PluginName String pluginName) {
    this.serviceUsers = serviceUsers;
    this.webUrl = webUrl;
    this.webhook = configs.getFromGerritConfig(pluginName, true).getString("discordWebhook");
  }

  @Override
  public void onRevisionCreated(RevisionCreatedListener.Event event) {
    ChangeInfo change = event.getChange();
    if (event.getRevision()._number == 1 && !Boolean.TRUE.equals(change.workInProgress)) {
      post(change, change.owner, "uploaded a new change", NEW);
    }
  }

  @Override
  public void onWorkInProgressStateChanged(WorkInProgressStateChangedListener.Event event) {
    ChangeInfo change = event.getChange();
    if (!Boolean.TRUE.equals(change.workInProgress)) {
      post(change, change.owner, "marked a change ready for review", NEW);
    }
  }

  @Override
  public void onCommentAdded(CommentAddedListener.Event event) {
    AccountInfo who = event.getWho();
    ChangeInfo change = event.getChange();
    if (isBot(who) || isOwner(change, who)) {
      return;
    }
    List<String> parts = new ArrayList<>();
    Integer vote = changedVote(event.getOldApprovals(), event.getApprovals());
    if (vote != null && vote != 0) {
      parts.add(String.format("Code-Review %+d", vote));
    }
    String message = event.getComment() == null ? "" : event.getComment();
    Matcher comments = INLINE_COMMENTS.matcher(message);
    if (comments.find()) {
      int count = Integer.parseInt(comments.group(1));
      parts.add(count + (count == 1 ? " comment" : " comments"));
    }
    if (!parts.isEmpty()) {
      post(change, who, "reviewed: " + String.join(", ", parts), REVIEWED);
    }
  }

  @Override
  public void onChangeMerged(ChangeMergedListener.Event event) {
    ChangeInfo change = event.getChange();
    post(change, change.owner, "change merged", MERGED);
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

  private boolean isBot(@Nullable AccountInfo account) {
    return account == null
        || account._accountId == null
        || serviceUsers.isServiceUser(Account.id(account._accountId));
  }

  private static boolean isOwner(ChangeInfo change, AccountInfo account) {
    return change.owner != null && account._accountId.equals(change.owner._accountId);
  }

  private static String nameOf(@Nullable AccountInfo account) {
    if (account == null) {
      return "someone";
    }
    if (account.username != null) {
      return account.username;
    }
    return account.name != null ? account.name : "someone";
  }

  private void post(ChangeInfo change, AccountInfo who, String action, int color) {
    if (webhook == null || webhook.isEmpty() || Boolean.TRUE.equals(change.isPrivate)) {
      return;
    }
    JsonObject author = new JsonObject();
    author.addProperty("name", nameOf(who) + " " + action);
    // Gerrit usernames are GitHub logins, since everyone signs in through GitHub.
    if (who != null && who.username != null) {
      author.addProperty("icon_url", "https://github.com/" + who.username + ".png");
    }
    JsonObject embed = new JsonObject();
    embed.add("author", author);
    embed.addProperty("title", "#" + change._number + " " + change.subject);
    embed.addProperty("url", webUrl + "c/" + change.project + "/+/" + change._number);
    embed.addProperty("color", color);
    JsonArray embeds = new JsonArray();
    embeds.add(embed);
    JsonObject body = new JsonObject();
    body.addProperty("username", "Gerrit");
    body.add("embeds", embeds);
    body.add("allowed_mentions", new JsonObject());

    HttpRequest request =
        HttpRequest.newBuilder(URI.create(webhook))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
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
