package tools.sunbird.opengraph;

import com.google.inject.servlet.ServletModule;

public class HttpModule extends ServletModule {
  @Override
  protected void configureServlets() {
    serve("/og/*").with(OpenGraph.class);
  }
}
