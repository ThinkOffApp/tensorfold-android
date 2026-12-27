// Run one turn in a fresh process using the same ABI as the Android chat bridge.
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <sys/resource.h>
#include <time.h>

extern void lf_mode(int plain);
extern int tf_chat_generate_messages(const char *, const uint8_t *, size_t,
    void (*)(void *, const uint8_t *, size_t), void *);

static long long millis(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return ts.tv_sec * 1000LL + ts.tv_nsec / 1000000;
}

static long long start, first;
static size_t printed;
static void output(void *unused, const uint8_t *bytes, size_t size) {
    (void)unused;
    if (size <= printed) return;
    if (!printed) first = millis() - start;
    fwrite(bytes + printed, 1, size - printed, stdout);
    printed = size;
}

int main(int argc, char **argv) {
    if (argc != 4 || (strcmp(argv[1], "plain") && strcmp(argv[1], "pgo"))) return 2;
    lf_mode(!strcmp(argv[1], "plain"));
    start = millis();
    int rc = tf_chat_generate_messages(argv[2], (const uint8_t *)argv[3], strlen(argv[3]), output, NULL);
    struct rusage usage = {0};
    getrusage(RUSAGE_SELF, &usage);
    fprintf(stderr, "\nPROBE mode=%s first_output_ms=%lld elapsed_ms=%lld peak_rss_kib=%ld\n",
            argv[1], first, millis() - start, usage.ru_maxrss);
    return rc;
}
