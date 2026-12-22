/* Hand-written config.h for building Survex's cavern for Cave Survey (Android and Linux).
 * It replaces the one autoconf makes. Keep it in step with survex/SURVEX_VERSION. */
#ifndef CAVE_SURVEY_SURVEX_CONFIG_H
#define CAVE_SURVEY_SURVEX_CONFIG_H
#define PACKAGE "survex"
#define PRETTYPACKAGE "Survex"
#define VERSION "1.4.24"
#define COMMAVERSION 1,4,24,0
#define PACKAGE_STRING "survex 1.4.24"
#define COPYRIGHT_MSG "Copyright (C) 1990-2026 Olly Betts"
#define COPYRIGHT_MSG_UTF8 "Copyright \xc2\xa9 1990-2026 Olly Betts"
#define HAVE_STRING_H 1
#define HAVE_STDINT_H 1
#define HAVE_HYPOT 1
#define HAVE_STRDUP 1
#define HAVE_SNPRINTF 1
#define HAVE_LROUND 1
#define HAVE_DECL_LROUND 1
#define HAVE_SETENV 1
#define HAVE_UNSETENV 1
#define HAVE_FMEMOPEN 1
#define HAVE_GETC_UNLOCKED 1
#define HAVE_PUTC_UNLOCKED 1
/* The app always sets SURVEXLIB to the folder holding en.msg, so this is only a fallback.
 * (Leaving DATADIR out hits a typo in message.c's other branch.) */
#define DATADIR "/nonexistent"

/* What configure's AH_BOTTOM adds. Only getc/putc use the _unlocked forms: Android has the
 * others only from API 28, and the app supports API 26. */
#define FEOF(F) feof(F)
#define FERROR(F) ferror(F)
#define FREAD(P, S, N, F) fread(P, S, N, F)
#define FWRITE_(P, S, N, F) fwrite(P, S, N, F)
#define GETC(F) getc_unlocked(F)
#define PUTC(C, F) putc_unlocked(C, F)
#define PUTCHAR(C) putchar_unlocked(C)

#ifndef __cplusplus
# include <stdbool.h>
# if __STDC_VERSION__ >= 202311L
# elif __STDC_VERSION__ >= 201112L
#  include <assert.h>
# endif
#endif
#endif
