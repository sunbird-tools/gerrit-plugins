package tools.sunbird.gerrit;

import com.google.gerrit.extensions.events.ChangeAbandonedListener;
import com.google.gerrit.extensions.events.ChangeMergedListener;
import com.google.gerrit.extensions.events.CommentAddedListener;
import com.google.gerrit.extensions.events.RevisionCreatedListener;
import com.google.gerrit.extensions.events.WorkInProgressStateChangedListener;
import com.google.gerrit.extensions.registration.DynamicSet;
import com.google.gerrit.server.git.validators.CommitValidationListener;
import com.google.inject.AbstractModule;

public class Module extends AbstractModule {
  @Override
  protected void configure() {
    DynamicSet.bind(binder(), CommentAddedListener.class).to(AutoSubmit.class);
    DynamicSet.bind(binder(), ChangeMergedListener.class).to(AutoSubmit.class);
    DynamicSet.bind(binder(), WorkInProgressStateChangedListener.class).to(AutoSubmit.class);

    DynamicSet.bind(binder(), RevisionCreatedListener.class).to(DiscordNotify.class);
    DynamicSet.bind(binder(), WorkInProgressStateChangedListener.class).to(DiscordNotify.class);
    DynamicSet.bind(binder(), CommentAddedListener.class).to(DiscordNotify.class);
    DynamicSet.bind(binder(), ChangeMergedListener.class).to(DiscordNotify.class);
    DynamicSet.bind(binder(), ChangeAbandonedListener.class).to(DiscordNotify.class);

    DynamicSet.bind(binder(), CommitValidationListener.class).to(SubjectCheck.class);
    DynamicSet.bind(binder(), RevisionCreatedListener.class).to(AreaTags.class);
  }
}
