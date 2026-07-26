/* tinycap.c
**
** Copyright 2011, The Android Open Source Project
**
** Redistribution and use in source and binary forms, with or without
** modification, are permitted provided that the following conditions are met:
**     * Redistributions of source code must retain the above copyright
**       notice, this list of conditions and the following disclaimer.
**     * Redistributions in binary form must reproduce the above copyright
**       notice, this list of conditions and the following disclaimer in the
**       documentation and/or other materials provided with the distribution.
**     * Neither the name of The Android Open Source Project nor the names of
**       its contributors may be used to endorse or promote products derived
**       from this software without specific prior written permission.
**
** THIS SOFTWARE IS PROVIDED BY The Android Open Source Project ``AS IS'' AND
** ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
** IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE
** ARE DISCLAIMED. IN NO EVENT SHALL The Android Open Source Project BE LIABLE
** FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL
** DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR
** SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER
** CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT
** LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY
** OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH
** DAMAGE.
*/

#include <tinyalsa/asoundlib.h>
#include <stdio.h>
#include <stdlib.h>
#include <stdint.h>
#include <signal.h>
#include <string.h>
#include <limits.h>

#define ID_RIFF 0x46464952
#define ID_WAVE 0x45564157
#define ID_FMT  0x20746d66
#define ID_DATA 0x61746164

#define FORMAT_PCM 1

struct wav_header {
    uint32_t riff_id;
    uint32_t riff_sz;
    uint32_t riff_fmt;
    uint32_t fmt_id;
    uint32_t fmt_sz;
    uint16_t audio_format;
    uint16_t num_channels;
    uint32_t sample_rate;
    uint32_t byte_rate;
    uint16_t block_align;
    uint16_t bits_per_sample;
    uint32_t data_id;
    uint32_t data_sz;
};

int capturing = 1;
int prinfo = 1;

/* OP-Rec live monitoring: -M <card> enables playback of the captured stream on
   that card (-O <device>, default 0). -1 = off. */
int mon_card = -1;
unsigned int mon_device = 0;
static int mon_warned = 0;

/* OP-Rec app monitoring: -S also writes the captured PCM to stdout as it is read,
   so the app can play it through a low-latency AudioTrack (routed to the phone
   speaker). Independent of -M. Never used together with the `--` stdout mode. */
int stream_stdout = 0;

unsigned int capture_sample(FILE *file, unsigned int card, unsigned int device,
                            unsigned int channels, unsigned int rate,
                            enum pcm_format format, unsigned int period_size,
                            unsigned int period_count, unsigned int capture_time);

void sigint_handler(int sig)
{
    if (sig == SIGINT){
        capturing = 0;
    }
}

int main(int argc, char **argv)
{
    FILE *file;
    struct wav_header header;
    unsigned int card = 0;
    unsigned int device = 0;
    unsigned int channels = 2;
    unsigned int rate = 48000;
    unsigned int bits = 16;
    unsigned int frames;
    unsigned int period_size = 1024;
    unsigned int period_count = 4;
    unsigned int capture_time = UINT_MAX;
    enum pcm_format format;
    int no_header = 0;
    int meter_only = 0;

    if (argc < 2) {
        fprintf(stderr, "Usage: %s {file.wav | --} [-D card] [-d device] [-c channels] "
                "[-r rate] [-b bits] [-p period_size] [-n n_periods] [-t time_in_seconds] "
                "[-M monitor_card] [-O monitor_device]\n\n"
                "Use -- for filename to send raw PCM to stdout\n", argv[0]);
        return 1;
    }

    if (strcmp(argv[1],"--") == 0) {
        file = stdout;
        prinfo = 0;
        no_header = 1;
    } else if (strcmp(argv[1],"--meter") == 0) {
        /* OP-Rec monitor mode: capture for metering only, write no file. */
        file = NULL;
        prinfo = 0;
        no_header = 1;
        meter_only = 1;
    } else {
        file = fopen(argv[1], "wb");
        if (!file) {
            fprintf(stderr, "Unable to create file '%s'\n", argv[1]);
            return 1;
        }
    }
    (void)meter_only;

    /* parse command line arguments */
    argv += 2;
    while (*argv) {
        if (strcmp(*argv, "-d") == 0) {
            argv++;
            if (*argv)
                device = atoi(*argv);
        } else if (strcmp(*argv, "-c") == 0) {
            argv++;
            if (*argv)
                channels = atoi(*argv);
        } else if (strcmp(*argv, "-r") == 0) {
            argv++;
            if (*argv)
                rate = atoi(*argv);
        } else if (strcmp(*argv, "-b") == 0) {
            argv++;
            if (*argv)
                bits = atoi(*argv);
        } else if (strcmp(*argv, "-D") == 0) {
            argv++;
            if (*argv)
                card = atoi(*argv);
        } else if (strcmp(*argv, "-p") == 0) {
            argv++;
            if (*argv)
                period_size = atoi(*argv);
        } else if (strcmp(*argv, "-n") == 0) {
            argv++;
            if (*argv)
                period_count = atoi(*argv);
        } else if (strcmp(*argv, "-t") == 0) {
            argv++;
            if (*argv)
                capture_time = atoi(*argv);
        } else if (strcmp(*argv, "-M") == 0) {
            argv++;
            if (*argv)
                mon_card = atoi(*argv);
        } else if (strcmp(*argv, "-O") == 0) {
            argv++;
            if (*argv)
                mon_device = atoi(*argv);
        } else if (strcmp(*argv, "-S") == 0) {
            stream_stdout = 1;
        }
        if (*argv)
            argv++;
    }

    header.riff_id = ID_RIFF;
    header.riff_sz = 0;
    header.riff_fmt = ID_WAVE;
    header.fmt_id = ID_FMT;
    header.fmt_sz = 16;
    header.audio_format = FORMAT_PCM;
    header.num_channels = channels;
    header.sample_rate = rate;

    switch (bits) {
    case 32:
        format = PCM_FORMAT_S32_LE;
        break;
    case 24:
        format = PCM_FORMAT_S24_LE;
        break;
    case 16:
        format = PCM_FORMAT_S16_LE;
        break;
    default:
        fprintf(stderr, "%u bits is not supported.\n", bits);
        return 1;
    }

    header.bits_per_sample = pcm_format_to_bits(format);
    header.byte_rate = (header.bits_per_sample / 8) * channels * rate;
    header.block_align = channels * (header.bits_per_sample / 8);
    header.data_id = ID_DATA;

    /* leave enough room for header */
    if (!no_header) {
        fseek(file, sizeof(struct wav_header), SEEK_SET);
    }

    /* install signal handler and begin capturing */
    signal(SIGINT, sigint_handler);
    frames = capture_sample(file, card, device, header.num_channels,
                            header.sample_rate, format,
                            period_size, period_count, capture_time);
    if (prinfo) {
        printf("Captured %u frames\n", frames);
    }

    /* write header now all information is known */
    if (!no_header) {
        header.data_sz = frames * header.block_align;
        header.riff_sz = header.data_sz + sizeof(header) - 8;
        fseek(file, 0, SEEK_SET);
        fwrite(&header, sizeof(struct wav_header), 1, file);
    }

    if (file) {
        fclose(file);
    }

    return 0;
}

unsigned int capture_sample(FILE *file, unsigned int card, unsigned int device,
                            unsigned int channels, unsigned int rate,
                            enum pcm_format format, unsigned int period_size,
                            unsigned int period_count, unsigned int capture_time)
{
    struct pcm_config config;
    struct pcm *pcm;
    char *buffer;
    unsigned int size;
    unsigned int frames_read;
    unsigned int total_frames_read;
    unsigned int bytes_per_frame;

    memset(&config, 0, sizeof(config));
    config.channels = channels;
    config.rate = rate;
    config.period_size = period_size;
    config.period_count = period_count;
    config.format = format;
    config.start_threshold = 0;
    config.stop_threshold = 0;
    config.silence_threshold = 0;

    pcm = pcm_open(card, device, PCM_IN, &config);
    if (!pcm || !pcm_is_ready(pcm)) {
        fprintf(stderr, "Unable to open PCM device (%s)\n",
                pcm_get_error(pcm));
        return 0;
    }

    /* OP-Rec live monitoring: a second PCM opened for playback on the phone, fed
       from the very same capture buffer. Same rate/format/channels as the input,
       so there is no conversion and no resampler in the path — just one period of
       latency. Playback is best-effort: if it can't open, or underruns, capture
       must never be disturbed (the recording is what matters). */
    struct pcm *out = NULL;
    if (mon_card >= 0) {
        struct pcm_config oc;
        memset(&oc, 0, sizeof(oc));
        oc.channels = channels;
        oc.rate = rate;
        oc.period_size = period_size;
        oc.period_count = 2;              /* shallowest safe buffer = lowest latency */
        oc.format = format;
        oc.start_threshold = period_size; /* start as soon as one period is queued */
        oc.stop_threshold = period_size * 2;
        oc.silence_threshold = 0;
        out = pcm_open((unsigned int)mon_card, mon_device, PCM_OUT, &oc);
        if (!out || !pcm_is_ready(out)) {
            fprintf(stderr, "MON open failed (%s)\n", pcm_get_error(out));
            if (out) { pcm_close(out); out = NULL; }
        } else {
            fprintf(stderr, "MON on: card %d device %u, %u ch %u hz %u bit\n",
                    mon_card, mon_device, channels, rate, pcm_format_to_bits(format));
        }
        fflush(stderr);
    }

    size = pcm_frames_to_bytes(pcm, pcm_get_buffer_size(pcm));
    buffer = malloc(size);
    if (!buffer) {
        fprintf(stderr, "Unable to allocate %u bytes\n", size);
        pcm_close(pcm);
        return 0;
    }

    if (prinfo) {
        printf("Capturing sample: %u ch, %u hz, %u bit\n", channels, rate,
           pcm_format_to_bits(format));
    }

    bytes_per_frame = pcm_frames_to_bytes(pcm, 1);
    total_frames_read = 0;
    frames_read = 0;
    /* OP-Rec: stream live per-channel peak levels (0..1) to stderr so the app
       can drive a real-time meter while the WAV is written to `file`. */
    /* meter works for any bit depth so USB devices other than the OP-XY (e.g. the
       Roland SP-404MKII is S16/48k) still drive the level display. */
    int meter_bits = pcm_format_to_bits(format);
    int meter_on = (channels >= 2) && (meter_bits == 16 || meter_bits == 24 || meter_bits == 32);
    int r;
    while (capturing) {
        /* Read ONE period at a time (not the whole ring): finer chunks mean lower
           monitor latency and smaller bursts to the speaker, and draining the ring
           more often is if anything safer against overrun. */
        r = pcm_readi(pcm, buffer, period_size);
        if (r < 0) {
            fprintf(stderr, "PCM read error (%d)\n", r);
            break;
        }
        frames_read = (unsigned int) r;
        total_frames_read += frames_read;
        if ((total_frames_read / rate) >= capture_time) {
            capturing = 0;
        }
        if (file && file != stdout &&
            fwrite(buffer, bytes_per_frame, frames_read, file) != frames_read) {
            fprintf(stderr,"Error capturing sample\n");
            break;
        }
        /* app monitor: raw interleaved PCM to stdout, one capture chunk at a time */
        if (stream_stdout && file != stdout && frames_read > 0) {
            fwrite(buffer, bytes_per_frame, frames_read, stdout);
            fflush(stdout);
        }
        /* Monitor first-class: push the frames we just read straight back out.
           An underrun here is recoverable and must not kill the capture. */
        if (out) {
            if (pcm_writei(out, buffer, frames_read) < 0) {
                if (!mon_warned) {
                    fprintf(stderr, "MON write error (%s)\n", pcm_get_error(out));
                    fflush(stderr);
                    mon_warned = 1;
                }
                pcm_stop(out);
                pcm_prepare(out);
            }
        }
        if (meter_on && frames_read > 0) {
            int64_t maxl = 0, maxr = 0;
            double full;
            unsigned int i;
            if (meter_bits == 16) {
                int16_t *s = (int16_t *)buffer;
                for (i = 0; i < frames_read; i++) {
                    int64_t a = s[i * channels], b = s[i * channels + 1];
                    if (a < 0) a = -a; if (b < 0) b = -b;
                    if (a > maxl) maxl = a; if (b > maxr) maxr = b;
                }
                full = 32768.0;
            } else { /* 24 or 32: samples sit in 32-bit containers */
                int32_t *s = (int32_t *)buffer;
                for (i = 0; i < frames_read; i++) {
                    int64_t a = s[i * channels], b = s[i * channels + 1];
                    if (a < 0) a = -a; if (b < 0) b = -b;
                    if (a > maxl) maxl = a; if (b > maxr) maxr = b;
                }
                full = 2147483648.0;
            }
            fprintf(stderr, "LV %.4f %.4f\n", (double)maxl / full, (double)maxr / full);
            fflush(stderr);
        }
    }

    free(buffer);
    if (out)
        pcm_close(out);
    pcm_close(pcm);
    return total_frames_read;
}

