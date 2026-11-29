/*
 * Derived from BearSSL 0.6 src/inner.h.
 * Copyright (c) 2016 Thomas Pornin <pornin@bolet.org>
 *
 * Permission is hereby granted, free of charge, to any person obtaining
 * a copy of this software and associated documentation files (the
 * "Software"), to deal in the Software without restriction, including
 * without limitation the rights to use, copy, modify, merge, publish,
 * distribute, sublicense, and/or sell copies of the Software, and to
 * permit persons to whom the Software is furnished to do so, subject to
 * the following conditions:
 *
 * The above copyright notice and this permission notice shall be
 * included in all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND,
 * EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF
 * MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
 * NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS
 * BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN
 * ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN
 * CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

#ifndef QUICK_PATH_BEARSSL_INNER_H
#define QUICK_PATH_BEARSSL_INNER_H

#include "bearssl_hash.h"

static inline void
br_enc32le(void *dst, uint32_t x)
{
    unsigned char *buf = dst;
    buf[0] = (unsigned char)x;
    buf[1] = (unsigned char)(x >> 8);
    buf[2] = (unsigned char)(x >> 16);
    buf[3] = (unsigned char)(x >> 24);
}

static inline void
br_enc32be(void *dst, uint32_t x)
{
    unsigned char *buf = dst;
    buf[0] = (unsigned char)(x >> 24);
    buf[1] = (unsigned char)(x >> 16);
    buf[2] = (unsigned char)(x >> 8);
    buf[3] = (unsigned char)x;
}

static inline uint32_t
br_dec32le(const void *src)
{
    const unsigned char *buf = src;
    return (uint32_t)buf[0]
        | ((uint32_t)buf[1] << 8)
        | ((uint32_t)buf[2] << 16)
        | ((uint32_t)buf[3] << 24);
}

static inline uint32_t
br_dec32be(const void *src)
{
    const unsigned char *buf = src;
    return ((uint32_t)buf[0] << 24)
        | ((uint32_t)buf[1] << 16)
        | ((uint32_t)buf[2] << 8)
        | (uint32_t)buf[3];
}

static inline void
br_enc64le(void *dst, uint64_t x)
{
    unsigned char *buf = dst;
    br_enc32le(buf, (uint32_t)x);
    br_enc32le(buf + 4, (uint32_t)(x >> 32));
}

static inline void
br_enc64be(void *dst, uint64_t x)
{
    unsigned char *buf = dst;
    br_enc32be(buf, (uint32_t)(x >> 32));
    br_enc32be(buf + 4, (uint32_t)x);
}

static inline uint64_t
br_dec64be(const void *src)
{
    const unsigned char *buf = src;
    return ((uint64_t)br_dec32be(buf) << 32)
        | (uint64_t)br_dec32be(buf + 4);
}

static inline void
br_range_dec32le(uint32_t *values, size_t count, const void *src)
{
    const unsigned char *buf = src;
    while (count-- > 0) {
        *values++ = br_dec32le(buf);
        buf += 4;
    }
}

static inline void
br_range_dec32be(uint32_t *values, size_t count, const void *src)
{
    const unsigned char *buf = src;
    while (count-- > 0) {
        *values++ = br_dec32be(buf);
        buf += 4;
    }
}

static inline void
br_range_enc32le(void *dst, const uint32_t *values, size_t count)
{
    unsigned char *buf = dst;
    while (count-- > 0) {
        br_enc32le(buf, *values++);
        buf += 4;
    }
}

static inline void
br_range_enc32be(void *dst, const uint32_t *values, size_t count)
{
    unsigned char *buf = dst;
    while (count-- > 0) {
        br_enc32be(buf, *values++);
        buf += 4;
    }
}

static inline void
br_range_dec64be(uint64_t *values, size_t count, const void *src)
{
    const unsigned char *buf = src;
    while (count-- > 0) {
        *values++ = br_dec64be(buf);
        buf += 8;
    }
}

static inline void
br_range_enc64be(void *dst, const uint64_t *values, size_t count)
{
    unsigned char *buf = dst;
    while (count-- > 0) {
        br_enc64be(buf, *values++);
        buf += 8;
    }
}

#endif
