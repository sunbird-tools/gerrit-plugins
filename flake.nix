{
  description = "The Gerrit plugin behind review.sunbird.tools";

  inputs.nixpkgs.url = "https://channels.nixos.org/nixos-unstable/nixexprs.tar.zst";

  outputs =
    { self, nixpkgs }:
    let
      inherit (nixpkgs) lib;
      forAllSystems = lib.genAttrs (lib.systems.doubles.linux ++ lib.systems.doubles.darwin);
      pkgsFor = system: nixpkgs.legacyPackages.${system} or (import nixpkgs { inherit system; });
    in
    {
      packages = forAllSystems (
        system:
        let
          pkgs = pkgsFor system;
        in
        {
          default = self.packages.${system}.sunbird;
          sunbird = pkgs.callPackage ./package.nix { jdk = pkgs.jdk25_headless; };
          opengraph = pkgs.callPackage ./opengraph/package.nix { jdk = pkgs.jdk25_headless; };
        }
      );

      devShells = forAllSystems (system: {
        default = (pkgsFor system).callPackage ./nix/shell.nix { };
      });
    };
}
