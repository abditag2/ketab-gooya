#include "cort.h"

#include <onnxruntime/onnxruntime_c_api.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static const OrtApi *ort;
static OrtEnv *env;
static pthread_once_t once = PTHREAD_ONCE_INIT;
static _Thread_local char message[512];

// Microsoft's builds of ONNX Runtime report its use to Microsoft over the internet, unless this is set before it
// starts (docs/Privacy.md of ONNX Runtime 1.32). This app tells nobody anything: it is set when the program is
// loaded, and again before the first use.
__attribute__((constructor)) static void quiet(void) { setenv("ORT_DISABLE_TELEMETRY", "1", 1); }

static void start(void) {
  quiet();
  ort = OrtGetApiBase()->GetApi(ORT_API_VERSION);
  if (ort == NULL) return;
  if (ort->CreateEnv(ORT_LOGGING_LEVEL_WARNING, "ketabgooya", &env) != NULL) {
    env = NULL;
    return;
  }
  OrtStatus *status = ort->DisableTelemetryEvents(env);
  if (status != NULL) ort->ReleaseStatus(status);
}

static int ready(void) {
  pthread_once(&once, start);
  if (ort != NULL && env != NULL) return 1;
  snprintf(message, sizeof message, "ONNX Runtime did not start");
  return 0;
}

/// Keeps the message of a failure and frees it. True when there was one.
static int failed(OrtStatus *status) {
  if (status == NULL) return 0;
  snprintf(message, sizeof message, "%s", ort->GetErrorMessage(status));
  ort->ReleaseStatus(status);
  return 1;
}

const char *ko_error(void) { return message; }

static KOSession *open_session(const char *path, int threads, int small) {
  if (!ready()) return NULL;
  OrtSessionOptions *options = NULL;
  OrtSession *session = NULL;
  if (failed(ort->CreateSessionOptions(&options))) return NULL;
  int ok = !failed(ort->SetIntraOpNumThreads(options, threads));
  if (ok && small) {
    ok = !failed(ort->DisableCpuMemArena(options)) && !failed(ort->DisableMemPattern(options)) &&
         !failed(ort->AddSessionConfigEntry(options, "session.disable_prepacking", "1"));
  }
  if (ok && failed(ort->CreateSession(env, path, options, &session))) session = NULL;
  ort->ReleaseSessionOptions(options);
  return (KOSession *)session;
}

KOSession *ko_open(const char *path, int threads) { return open_session(path, threads, 0); }

KOSession *ko_open_small(const char *path, int threads) { return open_session(path, threads, 1); }

char *ko_metadata(const KOSession *session, const char *key) {
  OrtAllocator *allocator = NULL;
  OrtModelMetadata *metadata = NULL;
  char *value = NULL;
  if (failed(ort->GetAllocatorWithDefaultOptions(&allocator))) return NULL;
  if (failed(ort->SessionGetModelMetadata((const OrtSession *)session, &metadata))) return NULL;
  int bad = failed(ort->ModelMetadataLookupCustomMetadataMap(metadata, allocator, key, &value));
  ort->ReleaseModelMetadata(metadata);
  if (bad || value == NULL) return NULL;
  char *copy = strdup(value);
  allocator->Free(allocator, value);
  return copy;
}

void ko_close(KOSession *session) {
  if (session != NULL) ort->ReleaseSession((OrtSession *)session);
}

size_t ko_output_count(const KOSession *session) {
  size_t n = 0;
  if (failed(ort->SessionGetOutputCount((const OrtSession *)session, &n))) return 0;
  return n;
}

char *ko_output_name(const KOSession *session, size_t index) {
  OrtAllocator *allocator = NULL;
  char *name = NULL;
  if (failed(ort->GetAllocatorWithDefaultOptions(&allocator))) return NULL;
  if (failed(ort->SessionGetOutputName((const OrtSession *)session, index, allocator, &name))) return NULL;
  char *copy = strdup(name);
  allocator->Free(allocator, name);
  return copy;
}

void ko_free_name(char *name) { free(name); }

KOValue *ko_tensor(int type, const void *data, size_t bytes, const int64_t *shape, size_t rank) {
  if (!ready()) return NULL;
  OrtAllocator *allocator = NULL;
  OrtValue *value = NULL;
  if (failed(ort->GetAllocatorWithDefaultOptions(&allocator))) return NULL;
  if (failed(ort->CreateTensorAsOrtValue(allocator, shape, rank, (ONNXTensorElementDataType)type, &value))) return NULL;
  if (bytes > 0) {
    void *to = NULL;
    if (failed(ort->GetTensorMutableData(value, &to))) {
      ort->ReleaseValue(value);
      return NULL;
    }
    memcpy(to, data, bytes);
  }
  return (KOValue *)value;
}

void ko_free(KOValue *value) {
  if (value != NULL) ort->ReleaseValue((OrtValue *)value);
}

int ko_run(KOSession *session, const char *const *input_names, const KOValue *const *inputs, size_t input_count,
           const char *const *output_names, size_t output_count, KOValue **outputs) {
  for (size_t i = 0; i < output_count; i++) outputs[i] = NULL;
  return failed(ort->Run((OrtSession *)session, NULL, input_names, (const OrtValue *const *)inputs, input_count,
                         output_names, output_count, (OrtValue **)outputs));
}

int ko_type(const KOValue *value) {
  OrtTensorTypeAndShapeInfo *info = NULL;
  ONNXTensorElementDataType type = ONNX_TENSOR_ELEMENT_DATA_TYPE_UNDEFINED;
  if (failed(ort->GetTensorTypeAndShape((const OrtValue *)value, &info))) return 0;
  int bad = failed(ort->GetTensorElementType(info, &type));
  ort->ReleaseTensorTypeAndShapeInfo(info);
  return bad ? 0 : (int)type;
}

size_t ko_rank(const KOValue *value) {
  OrtTensorTypeAndShapeInfo *info = NULL;
  size_t rank = 0;
  if (failed(ort->GetTensorTypeAndShape((const OrtValue *)value, &info))) return 0;
  if (failed(ort->GetDimensionsCount(info, &rank))) rank = 0;
  ort->ReleaseTensorTypeAndShapeInfo(info);
  return rank;
}

int ko_shape(const KOValue *value, int64_t *shape, size_t rank) {
  OrtTensorTypeAndShapeInfo *info = NULL;
  if (failed(ort->GetTensorTypeAndShape((const OrtValue *)value, &info))) return 1;
  int bad = failed(ort->GetDimensions(info, shape, rank));
  ort->ReleaseTensorTypeAndShapeInfo(info);
  return bad;
}

void *ko_data(KOValue *value) {
  void *data = NULL;
  if (failed(ort->GetTensorMutableData((OrtValue *)value, &data))) return NULL;
  return data;
}
