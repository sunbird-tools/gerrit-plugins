{
  bazelisk,
  coreutils,
  gawk,
  gcc,
  git,
  gnugrep,
  mkShellNoCC,
  zip,
}:
mkShellNoCC {
  strictDeps = true;
  nativeBuildInputs = [
    bazelisk
    coreutils
    gawk
    gcc
    git
    gnugrep
    zip
  ];
}
