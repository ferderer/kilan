/* generated from net.kl */
#include "kilan.h"
int64_t dev_example_net_open(kl_bytes host, int64_t port, kl_error *error);
void dev_example_net_send(int64_t connection, kl_bytes bytes, kl_error *error);
kl_bytes dev_example_net_receive(int64_t connection, kl_error *error);
void dev_example_net_close(int64_t connection);
