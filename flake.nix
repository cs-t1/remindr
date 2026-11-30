{
  description = "remindr — calendar, notes and reminders for Android";

  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";
    flake-utils.url = "github:numtide/flake-utils";
  };

  outputs =
    { nixpkgs, flake-utils, ... }:
    flake-utils.lib.eachSystem [ "aarch64-darwin" "x86_64-darwin" "x86_64-linux" "aarch64-linux" ] (
      system:
      let
        pkgs = import nixpkgs {
          inherit system;
          config = {
            allowUnfree = true;
            android_sdk.accept_license = true;
          };
        };

        abi = if pkgs.stdenv.hostPlatform.isAarch64 then "arm64-v8a" else "x86_64";

        android = pkgs.androidenv.composeAndroidPackages {
          platformVersions = [ "36" "37.2" ];
          buildToolsVersions = [ "37.0.0" ];
          includeEmulator = true;
          includeSystemImages = true;
          systemImageTypes = [ "google_apis" ];
          abiVersions = [ abi ];
        };

        sdk = "${android.androidsdk}/libexec/android-sdk";
        jdk = pkgs.jdk17;

        emulator = pkgs.writeShellApplication {
          name = "remindr-emulator";
          runtimeInputs = [ jdk ];
          inheritPath = true;
          runtimeEnv = {
            ANDROID_HOME = sdk;
            ANDROID_SDK_ROOT = sdk;
            SYSTEM_IMAGE = "system-images;android-36;google_apis;${abi}";
          };
          text = builtins.readFile ./nix/emulator.sh;
        };
      in
      {
        packages.emulator = emulator;

        devShells.default = pkgs.mkShell {
          packages = [
            jdk
            android.androidsdk
            emulator
          ];
          ANDROID_HOME = sdk;
          ANDROID_SDK_ROOT = sdk;
          JAVA_HOME = jdk.home;
          GRADLE_OPTS = "-Dorg.gradle.project.android.aapt2FromMavenOverride=${sdk}/build-tools/37.0.0/aapt2";
          shellHook = ''
            export PATH="${sdk}/platform-tools:${sdk}/emulator:$PATH"
          '';
        };
      }
    );
}
