// SPDX-License-Identifier: GPL-3.0-or-later
// The program behind a Home Screen icon that stands for an Android app (AndroidApps.java). Its
// name is the Android package's. It asks the panel to open that package, by writing a file the
// panel watches, and ends: iOS goes back to the Home Screen under the Android app.
// Built without Apple's SDK (scripts/build-androidapp.sh), hence the declarations.
#define O_WRONLY 0x0001
#define O_CREAT 0x0200
#define O_TRUNC 0x0400
#define O_NOFOLLOW 0x0100
extern int open(const char*, int, ...);
extern int close(int);
extern void _exit(int) __attribute__((noreturn));

static const char kDir[] = "/private/var/mobile/Media/iDroidOpen/";

int main(int argc, char** argv) {
  if (argc < 1) _exit(2);
  const char* name = argv[0];
  for (const char* p = name; *p; ++p)
    if (*p == '/') name = p + 1;
  char path[sizeof kDir + 256];
  unsigned n = 0;
  while (kDir[n]) { path[n] = kDir[n]; ++n; }
  for (; *name && n < sizeof path - 1; ++n) path[n] = *name++;
  path[n] = 0;
  if (*name) _exit(2);
  int fd = open(path, O_WRONLY | O_CREAT | O_TRUNC | O_NOFOLLOW, 0600);
  if (fd < 0) _exit(1);
  close(fd);
  _exit(0);
}
