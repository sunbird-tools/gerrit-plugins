package tools.sunbird.opengraph.api;

/** The link preview of a change, as a contributor sees it. */
public interface Preview {
  String project();

  int change();

  /** Adds a line of the form "Name: value". */
  void addField(String name, String value);

  /** Adds a link to the line of links that ends the preview. */
  void addLink(String text, String url);
}
