/* Native-format export support for the pinned LearnKit arm64 build.
 * No credential/key hooks, debugger, or general memory dumps.
 */
#include "jni.h"
typedef unsigned long U;
typedef unsigned int I;
typedef unsigned char B;
typedef long S;
typedef struct {
  I type, flags;
  U offset, vaddr, paddr, filesz, memsz, align;
} Phdr;
typedef struct {
  U base;
  const char* name;
  const Phdr* phdr;
  unsigned short phnum;
} Info;
extern int dl_iterate_phdr(int (*)(Info*, U, void*), void*);
extern int open(const char*, int, ...), close(int),
    sscanf(const char*, const char*, ...);
extern S read(int, void*, U), pread(int, void*, U, long),
    write(int, const void*, U);
extern void *malloc(U), *calloc(U, U);
extern void free(void*);
extern char* strstr(const char*, const char*);
extern void* memmem(const void*, U, const void*, U);
static U base;
static _Atomic U done;
static _Atomic int cancelled;
static U stats[48];
typedef struct {
  U lo, hi;
} Range;
static Range ranges[8192];
static int nr;
static int module(Info* p, U s, void* x) {
  (void)s;
  (void)x;
  if (p->name && strstr(p->name, "/libLearnKit.so")) {
    base = p->base;
    return 1;
  }
  return 0;
}
static U canonical(U p) { return p & 0x00ffffffffffffffUL; }
static int readable(U p, U size) {
  p = canonical(p);
  if (p < 0x100000000UL || (p & 7) || size > 4096) return 0;
  int lo = 0, hi = nr - 1;
  while (lo <= hi) {
    int m = (lo + hi) / 2;
    if (p < ranges[m].lo)
      hi = m - 1;
    else if (p >= ranges[m].hi)
      lo = m + 1;
    else
      return p + size <= ranges[m].hi;
  }
  return 0;
}
static int maps(void) {
  int fd = open("/proc/self/maps", 0);
  if (fd < 0) return 0;
  char* buf = malloc(1048576);
  if (!buf) {
    close(fd);
    return 0;
  }
  S n = 0, k;
  while (n < 1048575 && (k = read(fd, buf + n, 1048575 - n)) > 0) n += k;
  close(fd);
  buf[n] = 0;
  nr = 0;
  char* line = buf;
  for (S i = 0; i <= n && nr < 8192; i++) {
    if (buf[i] != '\n' && buf[i]) continue;
    buf[i] = 0;
    U a, b;
    char p[5] = {0};
    if (sscanf(line, "%lx-%lx %4s", &a, &b, p) == 3 && p[0] == 'r' &&
        p[1] == 'w' && !strstr(line, "stack") && !strstr(line, "dalvik") &&
        (!strstr(line, "/") || strstr(line, "libLearnKit.so"))) {
      ranges[nr++] = (Range){a, b};
    }
    line = buf + i + 1;
  }
  free(buf);
  return nr;
}
static int valid_stream(int mem, U p, U* len) {
  U v[4];
  if (!readable(p, 32) || pread(mem, v, 32, p) != 32) return 0;
  if (v[0] != base + 0x37a0288 || v[1] < 128 || v[1] > 2147483647UL ||
      v[2] != base + 0x242b254 || !readable(v[3], 8))
    return 0;
  *len = v[1];
  return 1;
}
JNIEXPORT jlongArray JNICALL
Java_local_yul_bookshelfexport_NativeExporter_listPdfs(JNIEnv* e, jclass c) {
  (void)c;
  base = 0;
  cancelled = 0;
  dl_iterate_phdr(module, 0);
  if (!base || !maps()) return 0;
  int mem = open("/proc/self/mem", 0);
  if (mem < 0) return 0;
  const U blockSize = 65536;
  B* block = malloc(blockSize);
  if (!block) {
    close(mem);
    return 0;
  }
  U candidate = 0, length = 0, count = 0, scanned = 0;
  jlong inputs[96];
  /* Retain only live input descriptors. Java associates these with the
   * book-opening lifecycle, including PDF documents cached by LearnKit. */
  for (int range = 0; range < nr && count < 32; range++) {
    U address = ranges[range].lo;
    if (address < 0x100000000UL) continue;
    while (address + 32 <= ranges[range].hi && count < 32) {
      if (cancelled) break;
      U wanted = ranges[range].hi - address;
      if (wanted > blockSize) wanted = blockSize;
      S size = pread(mem, block, wanted, address);
      if (size < 32) break;
      scanned += size;
      for (U offset = 0; offset + 32 <= (U)size; offset += 8) {
        U object = address + offset;
        if (object >= (U)block && object < (U)block + blockSize) continue;
        U* fields = (U*)(block + offset);
        if (fields[0] != base + 0x37a0288 || fields[2] != base + 0x242b254)
          continue;
        U fileSize;
        int duplicate = 0;
        for (U index = 0; index < count; index++) {
          if ((U)inputs[index * 3 + 1] == fields[1] &&
              (U)inputs[index * 3 + 2] == fields[3])
            duplicate = 1;
        }
        if (duplicate || !valid_stream(mem, object, &fileSize)) continue;
        candidate = object;
        length = fileSize;
        inputs[count * 3] = object;
        inputs[count * 3 + 1] = fileSize;
        inputs[count * 3 + 2] = fields[3];
        count++;
      }
      address += ((U)size - 24) & ~7UL;
    }
  }
  free(block);
  close(mem);
  for (int index = 0; index < 48; index++) stats[index] = 0;
  stats[0] = base;
  stats[1] = nr;
  stats[2] = scanned;
  stats[5] = candidate;
  stats[6] = count;
  stats[7] = length;
  jlongArray result = (*e)->NewLongArray(e, count * 3);
  (*e)->SetLongArrayRegion(e, result, 0, count * 3, inputs);
  return result;
}

typedef int (*ReadAt)(void*, B*, U, U);
JNIEXPORT jint JNICALL Java_local_yul_bookshelfexport_NativeExporter_savePdf(
    JNIEnv* e, jclass c, jlong handle, jlong size, jstring path) {
  (void)c;
  done = 0;
  cancelled = 0;
  if (!base || !maps()) return -1;
  int mem = open("/proc/self/mem", 0);
  U actual;
  if (mem < 0 || !valid_stream(mem, handle, &actual) || actual != (U)size) {
    if (mem >= 0) close(mem);
    return -2;
  }
  close(mem);
  ReadAt fn = (ReadAt)(base + 0x3516594);
  B first[16], last[128];
  if (!fn((void*)handle, first, 16, 0) || first[0] != '%' || first[1] != 'P' ||
      first[2] != 'D' || first[3] != 'F' || first[4] != '-')
    return -3;
  if (!fn((void*)handle, last, 128, size - 128) ||
      !memmem(last, 128, "%%EOF", 5))
    return -4;
  const char* p = (*e)->GetStringUTFChars(e, path, 0);
  int out = open(p, 1 | 64 | 512, 0600);
  (*e)->ReleaseStringUTFChars(e, path, p);
  if (out < 0) return -5;
  B* buf = malloc(65536);
  if (!buf) {
    close(out);
    return -6;
  }
  int result = 0;
  while (done < (U)size && !cancelled) {
    U n = (U)size - done;
    if (n > 65536) n = 65536;
    if (!fn((void*)handle, buf, n, done)) {
      result = -7;
      break;
    }
    U w = 0;
    while (w < n) {
      S k = write(out, buf + w, n - w);
      if (k <= 0) {
        result = -8;
        break;
      }
      w += k;
    }
    if (result) break;
    done += n;
  }
  if (cancelled) result = -9;
  free(buf);
  close(out);
  return result;
}
JNIEXPORT jlong JNICALL
Java_local_yul_bookshelfexport_NativeExporter_progress(JNIEnv* e, jclass c) {
  (void)e;
  (void)c;
  return done;
}
JNIEXPORT void JNICALL
Java_local_yul_bookshelfexport_NativeExporter_cancel(JNIEnv* e, jclass c) {
  (void)e;
  (void)c;
  cancelled = 1;
}

JNIEXPORT jlongArray JNICALL
Java_local_yul_bookshelfexport_NativeExporter_diagnostics(JNIEnv* e, jclass c) {
  (void)c;
  jlongArray a = (*e)->NewLongArray(e, 48);
  (*e)->SetLongArrayRegion(e, a, 0, 48, (jlong*)stats);
  return a;
}
