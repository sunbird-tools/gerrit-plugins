package tools.sunbird.gerrit;

import com.google.gerrit.extensions.annotations.PluginName;
import com.google.gerrit.server.account.ServiceUserClassifier;
import com.google.gerrit.server.config.PluginConfigFactory;
import com.google.gerrit.server.events.CommitReceivedEvent;
import com.google.gerrit.server.git.validators.CommitValidationException;
import com.google.gerrit.server.git.validators.CommitValidationListener;
import com.google.gerrit.server.git.validators.CommitValidationMessage;
import com.google.gerrit.server.project.NoSuchProjectException;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import org.eclipse.jgit.lib.Config;
import org.eclipse.jgit.revwalk.FooterLine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Rejects commits whose subject does not match the {@code subject.pattern} of the project's
 * sunbird.config, and commits that credit an AI tool as a co-author.
 *
 * <p>Changes imported from pull requests are uploaded by a service user and are left alone, since
 * rejecting them would only stop the import.
 */
@Singleton
public class SubjectCheck implements CommitValidationListener {
  private static final Logger LOG = LoggerFactory.getLogger(SubjectCheck.class);
  private static final Pattern AI_CO_AUTHOR =
      Pattern.compile(
          "claude|anthropic|copilot|cursor|openai|chatgpt|gemini|codex", Pattern.CASE_INSENSITIVE);

  private final PluginConfigFactory configs;
  private final ServiceUserClassifier serviceUsers;
  private final String pluginName;

  @Inject
  SubjectCheck(
      PluginConfigFactory configs,
      ServiceUserClassifier serviceUsers,
      @PluginName String pluginName) {
    this.configs = configs;
    this.serviceUsers = serviceUsers;
    this.pluginName = pluginName;
  }

  @Override
  public List<CommitValidationMessage> onCommitReceived(CommitReceivedEvent event)
      throws CommitValidationException {
    if (event.getRefName().startsWith("refs/meta/")
        || serviceUsers.isServiceUser(event.user.getAccountId())) {
      return List.of();
    }
    Config config;
    try {
      config =
          configs.getProjectPluginConfigWithInheritance(event.project.getNameKey(), pluginName);
    } catch (NoSuchProjectException e) {
      return List.of();
    }

    String subject = event.commit.getShortMessage();
    String pattern = config.getString("subject", null, "pattern");
    if (pattern != null) {
      Pattern compiled;
      try {
        compiled = Pattern.compile(pattern);
      } catch (PatternSyntaxException e) {
        LOG.warn("subject.pattern of {} does not compile", event.project.getName(), e);
        return List.of();
      }
      if (!compiled.matcher(subject).find()) {
        String hint = config.getString("subject", null, "hint");
        throw new CommitValidationException(
            String.format(
                "subject \"%s\" of %s does not match %s%s",
                subject,
                event.commit.abbreviate(7).name(),
                pattern,
                hint == null ? "" : ": " + hint));
      }
    }

    for (FooterLine footer : event.commit.getFooterLines()) {
      if (footer.getKey().equalsIgnoreCase("Co-authored-by")
          && AI_CO_AUTHOR.matcher(footer.getValue()).find()) {
        throw new CommitValidationException(
            String.format(
                "%s credits an AI tool as a co-author (%s), drop the trailer",
                event.commit.abbreviate(7).name(), footer.getValue()));
      }
    }
    return List.of();
  }
}
