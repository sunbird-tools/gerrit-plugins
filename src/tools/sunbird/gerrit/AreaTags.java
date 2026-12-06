package tools.sunbird.gerrit;

import com.google.gerrit.extensions.annotations.PluginName;
import com.google.gerrit.extensions.api.GerritApi;
import com.google.gerrit.extensions.api.changes.ChangeApi;
import com.google.gerrit.extensions.api.changes.HashtagsInput;
import com.google.gerrit.extensions.api.changes.ReviewerInput;
import com.google.gerrit.extensions.common.ChangeInfo;
import com.google.gerrit.extensions.events.RevisionCreatedListener;
import com.google.gerrit.entities.Project;
import com.google.gerrit.server.account.AccountCache;
import com.google.gerrit.server.account.AccountState;
import com.google.gerrit.server.config.PluginConfigFactory;
import com.google.gerrit.server.git.WorkQueue;
import com.google.gerrit.server.project.NoSuchProjectException;
import com.google.gerrit.server.util.ManualRequestContext;
import com.google.gerrit.server.util.OneOffRequestContext;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Future;
import org.eclipse.jgit.lib.Config;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Tags each change with the areas of the project its files are in, and adds their reviewers.
 *
 * <p>Areas are the {@code area} subsections of the project's sunbird.config, each with path
 * prefixes and optional reviewers. Tags are only added, so a tag removed by hand stays removed
 * until a new patch set touches its area again.
 */
@Singleton
public class AreaTags implements RevisionCreatedListener {
  private static final Logger LOG = LoggerFactory.getLogger(AreaTags.class);
  private static final String TAGGER = "sunbird-ci";

  private final PluginConfigFactory configs;
  private final AccountCache accountCache;
  private final OneOffRequestContext requestContext;
  private final GerritApi gerritApi;
  private final WorkQueue workQueue;
  private final String pluginName;

  @Inject
  AreaTags(
      PluginConfigFactory configs,
      AccountCache accountCache,
      OneOffRequestContext requestContext,
      GerritApi gerritApi,
      WorkQueue workQueue,
      @PluginName String pluginName) {
    this.configs = configs;
    this.accountCache = accountCache;
    this.requestContext = requestContext;
    this.gerritApi = gerritApi;
    this.workQueue = workQueue;
    this.pluginName = pluginName;
  }

  @Override
  public void onRevisionCreated(RevisionCreatedListener.Event event) {
    ChangeInfo change = event.getChange();
    int patchSet = event.getRevision()._number;
    @SuppressWarnings("unused")
    Future<?> possiblyIgnoredError =
        workQueue
            .getDefaultQueue()
            .submit(
                () -> {
                  try {
                    tag(change, patchSet);
                  } catch (Exception e) {
                    LOG.error("Cannot tag change {}", change._number, e);
                  }
                });
  }

  private void tag(ChangeInfo change, int patchSet) throws Exception {
    Config config;
    try {
      config =
          configs.getProjectPluginConfigWithInheritance(
              Project.nameKey(change.project), pluginName);
    } catch (NoSuchProjectException e) {
      return;
    }
    Set<String> areas = config.getSubsections("area");
    if (areas.isEmpty()) {
      return;
    }

    Optional<AccountState> tagger = accountCache.getByUsername(TAGGER);
    if (tagger.isEmpty()) {
      LOG.warn("No account {} to tag changes as", TAGGER);
      return;
    }
    try (ManualRequestContext ctx = requestContext.openAs(tagger.get().account().id())) {
      ChangeApi api = gerritApi.changes().id(change.project, change._number);
      Set<String> paths = api.revision(patchSet).files().keySet();
      Set<String> tags = new TreeSet<>();
      Set<String> reviewers = new HashSet<>();
      for (String area : areas) {
        String[] prefixes = config.getStringList("area", area, "path");
        boolean touched =
            paths.stream()
                .anyMatch(
                    path -> {
                      for (String prefix : prefixes) {
                        if (path.startsWith(prefix)) {
                          return true;
                        }
                      }
                      return false;
                    });
        if (touched) {
          tags.add(area);
          reviewers.addAll(Set.of(config.getStringList("area", area, "reviewer")));
        }
      }

      Set<String> missing = new TreeSet<>(tags);
      if (change.hashtags != null) {
        missing.removeAll(change.hashtags);
      }
      if (!missing.isEmpty()) {
        api.setHashtags(new HashtagsInput(missing));
      }
      if (change.owner != null) {
        reviewers.remove(change.owner.username);
      }
      for (String reviewer : reviewers) {
        ReviewerInput input = new ReviewerInput();
        input.reviewer = reviewer;
        api.addReviewer(input);
      }
    }
  }
}
