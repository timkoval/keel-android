{ pkgs, ... }:
{
  languages.java.enable = true;
  android.enable = true;
  packages = [ pkgs.git ];
}
