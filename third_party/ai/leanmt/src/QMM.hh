// Modified for MOTD: release the calling thread's context and pool on trim.
#pragma once
#include <cstddef>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <string>
#include <vector>

#include "Tensor.hh"

namespace leanmt::qmm {

constexpr float kInt8Maxf = 127.0F;

// Multiplies int8-quantized weights with ruy. All functions operate on ruy;
// the backend abstraction was removed since ruy is the sole provider.
namespace detail {

Tensor affine(const Tensor& x, const Tensor& W, const Tensor& b, float a_quant,
              float b_quant, const std::string& name = "");

Tensor prepare_bias(const Tensor& W, const Tensor& b, float a_quant,
                    float b_quant, const std::string& name = "");

Tensor affine_with_prepared_bias(const Tensor& x, const Tensor& W,
                                 const Tensor& prepared_bias, float a_quant,
                                 float b_quant, const std::string& name = "");

// affine() whose epilogue is fused: the int32 accumulators are unquantized,
// biased, relu'd and requantized with `out_quant` in one pass, returning the
// i8 tensor a following affine_quantized() consumes directly. The f32
// intermediate is never materialized.
Tensor affine_relu_requantize(const Tensor& x, const Tensor& W,
                              const Tensor& prepared_bias, float a_quant,
                              float b_quant, float out_quant,
                              const std::string& name = "");

// affine() for an input already quantized with `a_quant`.
Tensor affine_quantized(const Tensor& x, const Tensor& W,
                        const Tensor& prepared_bias, float a_quant,
                        float b_quant, const std::string& name = "");

// One multiply of x against a column-concatenation of weight matrices that
// share x's quantized form (their calibrated activation alphas are equal
// because they consume the same tensor). x is quantized once, multiplied
// once, and each segment is dequantized with its own weight multiplier into
// its own output tensor. `W` must have model-lifetime-stable storage: its
// pack is cached in the persistent per-thread context.
std::vector<Tensor> affine_segmented(const Tensor& x, const Tensor& W,
                                     const Tensor& prepared_bias,
                                     float a_quant,
                                     const std::vector<float>& b_quants,
                                     const std::vector<size_t>& segment_cols,
                                     const std::string& name = "");

Tensor select_columns(const Tensor& W, const std::vector<uint32_t>& indices,
                      const std::string& name = "");

Tensor dot(const Tensor& x, const Tensor& W, float a_quant, float b_quant,
           const std::string& name = "");

void prepare_weight_transposed(const float* weights, int8_t* prepared,
                               float quantization_multiplier, size_t cols,
                               size_t rows);
void prepare_weight_quantized_transposed(const int8_t* input, int8_t* output,
                                         size_t rows, size_t cols);

// Drops the calling thread's cached packs of heap-owned (standalone) weight
// tensors. Must run before those tensors are freed — the cache is keyed by
// data pointer, and a later allocation reusing the address would hit a stale
// pack.
void clear_standalone_pack_cache();

// Drops ALL pack caches on the calling thread (both the per-decode cache for
// heap tensors and the "persistent" one for model tensors). Called by
// Model::forward when the model that last ran on this thread changes — the
// persistent cache keys packs by data pointer, which is only sound while the
// pointed-to model tensors are alive and never re-mapped.
void clear_all_pack_caches();

void set_num_threads(size_t threads);
size_t num_threads();

}  // namespace detail

Tensor affine(const Tensor& x, const Tensor& W, const Tensor& b, float a_quant,
              float b_quant, const std::string& name = "");

Tensor prepare_bias(const Tensor& W, const Tensor& b, float a_quant,
                    float b_quant, const std::string& name = "");

Tensor affine_with_prepared_bias(const Tensor& x, const Tensor& W,
                                 const Tensor& prepared_bias, float a_quant,
                                 float b_quant, const std::string& name = "");

Tensor affine_relu_requantize(const Tensor& x, const Tensor& W,
                              const Tensor& prepared_bias, float a_quant,
                              float b_quant, float out_quant,
                              const std::string& name = "");

Tensor affine_quantized(const Tensor& x, const Tensor& W,
                        const Tensor& prepared_bias, float a_quant,
                        float b_quant, const std::string& name = "");

std::vector<Tensor> affine_segmented(const Tensor& x, const Tensor& W,
                                     const Tensor& prepared_bias, float a_quant,
                                     const std::vector<float>& b_quants,
                                     const std::vector<size_t>& segment_cols,
                                     const std::string& name = "");

Tensor select_columns(const Tensor& W, const std::vector<uint32_t>& indices,
                      const std::string& name = "");

Tensor dot(const Tensor& x, const Tensor& W, float a_quant, float b_quant,
           const std::string& name = "");

void prepare_weight_transposed(const float* weights, int8_t* prepared,
                               float quantization_multiplier, size_t cols,
                               size_t rows);
void prepare_weight_quantized_transposed(const int8_t* input, int8_t* output,
                                         size_t rows, size_t cols);

void clear_standalone_pack_cache();

// Drops ALL pack caches on the calling thread (both the per-decode cache for
// heap tensors and the "persistent" one for model tensors). Called by
// Model::forward when the model that last ran on this thread changes — the
// persistent cache keys packs by data pointer, which is only sound while the
// pointed-to model tensors are alive and never re-mapped.
void clear_all_pack_caches();

// Release pack caches, scratch buffers and worker pools on the calling thread.
void release_thread_contexts();

// Threading for GEMM work inside a single translate call (intra-op). leanmt
// runs the decode loop on the caller's thread (Blocking) or per-request
// worker threads (Async); each such CPU thread owns a thread_local
// ruy::Context whose multi-threaded Mul work goes to that context's own ruy
// thread pool.
//
// set_num_threads changes the pool size for the calling thread's contexts
// immediately and sets the process-wide default that other threads adopt
// when their contexts lazily initialize. Ruy splits GEMMs over rows/columns
// only (never the reduction K dimension), so results are bit-identical at
// any thread count. Pool threads are created lazily on the first
// multi-threaded Mul. Defaults: 2 (see the reference-arm64 sweep evidence in
// PR #6 / NEU-23), or the LEANMT_THREADS environment variable at process
// start.
void set_num_threads(size_t threads);

// The current process-wide default — what newly initialized per-thread
// contexts adopt.
size_t num_threads();

}  // namespace leanmt::qmm
