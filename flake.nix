{
  description = "LT<sub>E</sub>X+ LS development environment";

  inputs.nixpkgs.url = "github:NixOS/nixpkgs/nixos-26.05";

  outputs =
    { self, nixpkgs }:
    let
      systems = [
        "aarch64-darwin"
        "x86_64-darwin"
        "aarch64-linux"
        "x86_64-linux"
      ];
      forAllSystems = f: nixpkgs.lib.genAttrs systems (system: f nixpkgs.legacyPackages.${system});
    in
    {
      devShells = forAllSystems (pkgs: {
        default = pkgs.mkShell {
          packages = [
            pkgs.jdk21
            pkgs.maven
            (pkgs.python313.withPackages (ps: [
              ps.xmlschema
              ps.semver
            ]))
          ];

          shellHook = ''
            export JAVA_HOME=${pkgs.jdk21.home}
            echo "ltex-ls-plus dev shell — java $(java -version 2>&1 | head -n 1), mvn $(mvn --version | head -n 1), python $(python --version)"
          '';
        };
      });
    };
}
