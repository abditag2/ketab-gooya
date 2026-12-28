// A few plain C functions over the ONNX Runtime C API: all that Ketab Gooya needs of it.
#ifndef CORT_H
#define CORT_H

#include <stddef.h>
#include <stdint.h>

typedef struct KOSession KOSession;
typedef struct KOValue KOValue;

// Element types, numbered as in ONNX.
enum { KO_FLOAT = 1, KO_UINT8 = 2, KO_INT32 = 6, KO_INT64 = 7, KO_BOOL = 9 };

/// What went wrong in the last call on this thread that failed.
const char *ko_error(void);

/// Loads a model from a file. NULL on failure.
KOSession *ko_open(const char *path, int threads);
/// As ko_open, but keeps the memory near the size of the model: no arena that keeps its peak, no memory plan, no
/// second (pre-packed) copy of the weights. The results are the same; a run takes a little longer.
KOSession *ko_open_small(const char *path, int threads);
void ko_close(KOSession *session);

/// What the makers of a model wrote in its file under `key`, or NULL. Free it with ko_free_name.
char *ko_metadata(const KOSession *session, const char *key);

size_t ko_output_count(const KOSession *session);
/// The name of an output, or NULL. Free it with ko_free_name.
char *ko_output_name(const KOSession *session, size_t index);
void ko_free_name(char *name);

/// A tensor with a copy of `data` (`bytes` long). A dimension may be 0. NULL on failure.
KOValue *ko_tensor(int type, const void *data, size_t bytes, const int64_t *shape, size_t rank);
void ko_free(KOValue *value);

/// Runs the model. `outputs` gets `output_count` values, which the caller frees. 0 on success.
int ko_run(KOSession *session, const char *const *input_names, const KOValue *const *inputs, size_t input_count,
           const char *const *output_names, size_t output_count, KOValue **outputs);

int ko_type(const KOValue *value);
size_t ko_rank(const KOValue *value);
int ko_shape(const KOValue *value, int64_t *shape, size_t rank);
/// The numbers of a tensor, owned by it.
void *ko_data(KOValue *value);

#endif
