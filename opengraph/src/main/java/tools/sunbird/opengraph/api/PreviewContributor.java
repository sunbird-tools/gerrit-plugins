package tools.sunbird.opengraph.api;

/**
 * Adds to the link preview of a change before it is served. Bind one with {@code
 * DynamicSet.bind(binder(), PreviewContributor.class).to(...)} in a plugin's {@code Gerrit-Module}.
 */
public interface PreviewContributor {
  void contribute(Preview preview);
}
