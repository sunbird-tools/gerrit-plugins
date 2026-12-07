{
  gerrit,
  jdk,
  lib,
  runCommand,
}:
{
  name,
  src,
  manifest,
  resources ? null,
}:
runCommand "${name}.jar" { nativeBuildInputs = [ jdk ]; } ''
  mkdir war classes
  (cd war && jar xf ${gerrit}/webapps/gerrit-*.war WEB-INF/lib)
  javac -source 21 -target 21 -nowarn -d classes \
    -cp $(echo war/WEB-INF/lib/*.jar | tr ' ' :) $(find ${src} -name '*.java')
  printf '%s\n' 'Gerrit-PluginName: ${name}' 'Gerrit-ApiType: plugin' ${lib.escapeShellArgs manifest} > manifest
  jar cfm $out manifest -C classes . ${lib.optionalString (resources != null) "-C ${resources} ."}
''
