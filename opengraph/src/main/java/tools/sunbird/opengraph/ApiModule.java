package tools.sunbird.opengraph;

import com.google.gerrit.extensions.registration.DynamicSet;
import com.google.inject.AbstractModule;
import tools.sunbird.opengraph.api.PreviewContributor;

public class ApiModule extends AbstractModule {
  @Override
  protected void configure() {
    DynamicSet.setOf(binder(), PreviewContributor.class);
  }
}
