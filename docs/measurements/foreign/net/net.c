#include "net.h"
#include <errno.h>
#include <netdb.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

static void raise_error(kl_error *error, const char *variant) { *error = (kl_error) {variant, strerror(errno)}; }

int64_t dev_example_net_open(kl_bytes host, int64_t port, kl_error *error) {
    char name[256], service[8];
    snprintf(name, sizeof name, "%.*s", (int) host.length, host.bytes);
    snprintf(service, sizeof service, "%d", (int) port);
    struct addrinfo wanted = {.ai_socktype = SOCK_STREAM}, *found;
    if (getaddrinfo(name, service, &wanted, &found) != 0) {
        *error = (kl_error) {"UnknownHost", "unknown host"};
        return 0;
    }
    int handle = -1;
    for (struct addrinfo *next = found; next && handle < 0; next = next->ai_next) {
        handle = socket(next->ai_family, next->ai_socktype, next->ai_protocol);
        if (connect(handle, next->ai_addr, next->ai_addrlen) != 0) {
            raise_error(error, errno == ECONNREFUSED ? "Refused" : "Interrupted");
            close(handle);
            handle = -1;
        } else {
            error->variant = NULL;
        }
    }
    freeaddrinfo(found);
    return handle;
}

void dev_example_net_send(int64_t connection, kl_bytes bytes, kl_error *error) {
    if (write((int) connection, bytes.bytes, bytes.length) < bytes.length) raise_error(error, "Interrupted");
}

kl_bytes dev_example_net_receive(int64_t connection, kl_error *error) {
    uint8_t *piece = malloc(8192);
    ssize_t length = read((int) connection, piece, 8192);
    if (length < 0) raise_error(error, "Interrupted");
    return (kl_bytes) {piece, length < 0 ? 0 : length};
}

void dev_example_net_close(int64_t connection) { close((int) connection); }
