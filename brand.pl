if (m{<string }) {
  s{(<string[^>]*>)(.*?)(</string>)}{
    my ($a, $b, $c) = ($1, $2, $3);
    $b =~ s/Angel Aura Amethyst/Glossy Launcher/g;
    $b =~ s/Amethyst/Glossy/g;
    $b =~ s/PojavLauncher/Glossy Launcher/g;
    $b =~ s/Pojav/Glossy/g;
    "$a$b$c"
  }ge;
}
