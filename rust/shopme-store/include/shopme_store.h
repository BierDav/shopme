#ifndef SHOPME_STORE_H
#define SHOPME_STORE_H

/*
 * shopme's Rust storage library. One JSON request in, one JSON response out:
 * {"ok": ...} or {"error": "..."}. Calls block; run them off the main thread.
 */

/* Handles `request` and returns a string to release with shopme_free. */
char *shopme_call(const char *request);

/* Releases a string shopme_call returned. */
void shopme_free(char *response);

#endif
