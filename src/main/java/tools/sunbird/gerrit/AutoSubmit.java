package tools.sunbird.gerrit;

import com.google.gerrit.extensions.api.GerritApi;
import com.google.gerrit.extensions.common.ChangeInfo;
import com.google.gerrit.extensions.events.ChangeEvent;
import com.google.gerrit.extensions.events.ChangeMergedListener;
import com.google.gerrit.extensions.events.CommentAddedListener;
import com.google.gerrit.extensions.events.WorkInProgressStateChangedListener;
import com.google.gerrit.extensions.restapi.ResourceConflictException;
import com.google.gerrit.extensions.restapi.RestApiException;
import com.google.gerrit.server.account.AccountCache;
import com.google.gerrit.server.account.AccountState;
import com.google.gerrit.server.git.WorkQueue;
import com.google.gerrit.server.util.ManualRequestContext;
import com.google.gerrit.server.util.OneOffRequestContext;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import java.util.Optional;
import java.util.concurrent.Future;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Submits the open changes of a branch that carry Auto-Submit +1 once they are submittable. */
@Singleton
public class AutoSubmit
    implements CommentAddedListener, ChangeMergedListener, WorkInProgressStateChangedListener {
  private static final Logger LOG = LoggerFactory.getLogger(AutoSubmit.class);
  private static final String SUBMITTER = "sunbird-ci";

  private final AccountCache accountCache;
  private final OneOffRequestContext requestContext;
  private final GerritApi gerritApi;
  private final WorkQueue workQueue;

  @Inject
  AutoSubmit(
      AccountCache accountCache,
      OneOffRequestContext requestContext,
      GerritApi gerritApi,
      WorkQueue workQueue) {
    this.accountCache = accountCache;
    this.requestContext = requestContext;
    this.gerritApi = gerritApi;
    this.workQueue = workQueue;
  }

  @Override
  public void onCommentAdded(CommentAddedListener.Event event) {
    submitLater(event);
  }

  @Override
  public void onChangeMerged(ChangeMergedListener.Event event) {
    submitLater(event);
  }

  @Override
  public void onWorkInProgressStateChanged(WorkInProgressStateChangedListener.Event event) {
    submitLater(event);
  }

  // A whole branch is checked, since a change whose parent merges becomes submittable without an
  // event of its own.
  private void submitLater(ChangeEvent event) {
    String query =
        String.format(
            "status:open label:Auto-Submit=1 is:submittable project:\"%s\" branch:\"%s\"",
            event.getChange().project, event.getChange().branch);
    @SuppressWarnings("unused")
    Future<?> possiblyIgnoredError =
        workQueue.getDefaultQueue().submit(() -> submitAll(query));
  }

  private void submitAll(String query) {
    Optional<AccountState> submitter = accountCache.getByUsername(SUBMITTER);
    if (submitter.isEmpty()) {
      LOG.warn("No account {} to submit changes as", SUBMITTER);
      return;
    }
    try (ManualRequestContext ctx = requestContext.openAs(submitter.get().account().id())) {
      for (ChangeInfo change : gerritApi.changes().query(query).get()) {
        try {
          gerritApi.changes().id(change.id).current().submit();
          LOG.info("Auto-submitted change {}", change._number);
        } catch (ResourceConflictException e) {
          LOG.info("Cannot auto-submit change {}: {}", change._number, e.getMessage());
        }
      }
    } catch (RestApiException e) {
      LOG.error("Cannot auto-submit changes for {}", query, e);
    }
  }
}
