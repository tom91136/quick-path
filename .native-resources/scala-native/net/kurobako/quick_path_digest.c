/* quick-path's C ABI wrapper around the vendored BearSSL 0.6 hash subset. */
#include <stdlib.h>
#include "vendor/bearssl/bearssl_hash.h"

typedef union {
    br_md5_context md5;
    br_sha1_context sha1;
    br_sha256_context sha256;
    br_sha512_context sha512;
} quick_path_digest_state;

typedef struct {
    int algorithm;
    quick_path_digest_state state;
} quick_path_digest_context;

void *
quick_path_digest_new(int algorithm)
{
    quick_path_digest_context *context = malloc(sizeof *context);
    if (context == NULL) {
        return NULL;
    }
    context->algorithm = algorithm;
    switch (algorithm) {
    case 1:
        br_md5_init(&context->state.md5);
        break;
    case 2:
        br_sha1_init(&context->state.sha1);
        break;
    case 3:
        br_sha256_init(&context->state.sha256);
        break;
    case 4:
        br_sha512_init(&context->state.sha512);
        break;
    default:
        free(context);
        return NULL;
    }
    return context;
}

void
quick_path_digest_update(void *opaque, const void *data, size_t length)
{
    quick_path_digest_context *context = opaque;
    switch (context->algorithm) {
    case 1:
        br_md5_update(&context->state.md5, data, length);
        break;
    case 2:
        br_sha1_update(&context->state.sha1, data, length);
        break;
    case 3:
        br_sha256_update(&context->state.sha256, data, length);
        break;
    case 4:
        br_sha512_update(&context->state.sha512, data, length);
        break;
    }
}

void
quick_path_digest_finish(void *opaque, void *output)
{
    quick_path_digest_context *context = opaque;
    switch (context->algorithm) {
    case 1:
        br_md5_out(&context->state.md5, output);
        break;
    case 2:
        br_sha1_out(&context->state.sha1, output);
        break;
    case 3:
        br_sha256_out(&context->state.sha256, output);
        break;
    case 4:
        br_sha512_out(&context->state.sha512, output);
        break;
    }
}

void
quick_path_digest_free(void *context)
{
    free(context);
}
