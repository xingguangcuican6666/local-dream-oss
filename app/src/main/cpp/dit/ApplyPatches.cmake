# Local fixes that have not landed in the pinned upstream revisions. A patch
# that already reverse-applies is left alone, so reconfiguring is idempotent.
function(apply_local_patch patch_file work_dir)
    execute_process(
        COMMAND git apply --reverse --check "${patch_file}"
        WORKING_DIRECTORY "${work_dir}"
        RESULT_VARIABLE already_applied
        OUTPUT_QUIET ERROR_QUIET
    )
    if(NOT already_applied EQUAL 0)
        execute_process(
            COMMAND git apply "${patch_file}"
            WORKING_DIRECTORY "${work_dir}"
            RESULT_VARIABLE patch_result
            ERROR_VARIABLE patch_error
        )
        if(NOT patch_result EQUAL 0)
            message(FATAL_ERROR "${patch_file}: ${patch_error}")
        endif()
    endif()
endfunction()
# Qwen Image 2.1 had no graph cuts, so its DiT always ran as one segment
# and failed wherever the HTP budget is smaller (the Xperia 1 V, v73, maps ~2 GiB).
# Cut the prelude and every block so --max-vram can stream it like FLUX.
apply_local_patch("${CMAKE_CURRENT_LIST_DIR}/stable-diffusion.cpp-qwen21-graph-cut.patch" "${SDCPP_DIR}")
# Keep each Z-Image refiner in one segment on memory-limited HTP devices.
apply_local_patch("${CMAKE_CURRENT_LIST_DIR}/stable-diffusion.cpp-zimage-graph-cut.patch" "${SDCPP_DIR}")
# Optional per-segment compute buffer ceiling on HTP backends (LOCALDREAM_HTP_MAX_COMPUTE_MIB, set
# by DitEngine on v73 only). Unset, nothing changes.
apply_local_patch("${CMAKE_CURRENT_LIST_DIR}/stable-diffusion.cpp-htp-compute-limit.patch" "${SDCPP_DIR}")
# Anima rope without GGML_OP_REPEAT: apply_rope() grew a size-1 first dimension to 2 and multiplied
# 2-float rows, which the HTP kernels run element by element (~60% of DiT time on v73). The rope is
# now x*C + swap_halves(x)*S on d_head-long rows, from tables built on the host.
apply_local_patch("${CMAKE_CURRENT_LIST_DIR}/stable-diffusion.cpp-anima-rope-table.patch" "${SDCPP_DIR}")
# v73 (8 Gen 2) DMA push: keep one ring entry per push when a transfer exceeds
# the 16-bit 2d descriptor fields. Kept separate so trees that already carry
# ggml.patch pick it up without a reset. Only libggml-htp-v73.so changes.
apply_local_patch("${CMAKE_CURRENT_LIST_DIR}/ggml-v73-dma.patch" "${SDCPP_DIR}/ggml")
# Pre-v79 (8 Gen 2/3) GroupNorm: keep f16 accumulators in qf32 like the f32
# path, as accum_finish() expects. Fixes black/solid-colour DiT VAE output.
# v79+ is bit-identical.
apply_local_patch("${CMAKE_CURRENT_LIST_DIR}/ggml-pre-v79-groupnorm.patch" "${SDCPP_DIR}/ggml")
# Single HTP device (always below v75, ndev 1 on v75+): measure how much the
# session can map (256 MiB steps, up to the old 3000 MiB, or the v75+ default)
# instead of assuming it, and expose it through ggml_backend_hexagon_dev_get_vmem
# so DitEngine can size --max-vram from it.
apply_local_patch("${CMAKE_CURRENT_LIST_DIR}/ggml-v73-vmem-measure.patch" "${SDCPP_DIR}/ggml")
# v73 (8 Gen 2): a dspqueue read/write failure marks the session lost and returns an error to the
# caller instead of GGML_ABORT, so the host process survives (and DitEngine can say why). v75+ keeps
# the upstream abort. Keep its hunks outside the vmem patch so both can be reverse-checked.
apply_local_patch("${CMAKE_CURRENT_LIST_DIR}/ggml-hexagon-soft-fail.patch" "${SDCPP_DIR}/ggml")
# HTP concat along dim 0 (3-D and up) copied one element at a time; copy it row by row. Used by the
# Anima rope table above.
apply_local_patch("${CMAKE_CURRENT_LIST_DIR}/ggml-hexagon-concat-rows.patch" "${SDCPP_DIR}/ggml")
# RMS_NORM_MUL_SILU (Wan VAE) on v73: its 2d DMA needs a plane-sized stride that the 16-bit descriptor
# cannot hold, so every transfer took the DSP's row-by-row cpu copy. Queue one 1d descriptor per row.
apply_local_patch("${CMAKE_CURRENT_LIST_DIR}/ggml-hexagon-rmsnorm-silu-dma.patch" "${SDCPP_DIR}/ggml")

apply_local_patch("${CMAKE_CURRENT_LIST_DIR}/ggml-q4-repack.patch" "${SDCPP_DIR}/ggml")

# Do not add a progress polling delay to every streamed weight batch.
apply_local_patch("${CMAKE_CURRENT_LIST_DIR}/stable-diffusion.cpp-loader-wakeup.patch" "${SDCPP_DIR}")

# Keep one bounded, encoder-local text embedding for repeated txt2img requests.
apply_local_patch("${CMAKE_CURRENT_LIST_DIR}/stable-diffusion.cpp-text-cache.patch" "${SDCPP_DIR}")

# Retain graph use counts so the backend can fuse single-consumer operations.
apply_local_patch("${CMAKE_CURRENT_LIST_DIR}/stable-diffusion.cpp-segment-uses.patch" "${SDCPP_DIR}")

# Use native packed CPU matmul when HTP lacks a text projection kernel.
apply_local_patch("${CMAKE_CURRENT_LIST_DIR}/stable-diffusion.cpp-cpu-projections.patch" "${SDCPP_DIR}")

# Avoid host staging and recycle consumed HTP activations between graph cuts.
apply_local_patch("${CMAKE_CURRENT_LIST_DIR}/ggml-hexagon-activation-copy.patch" "${SDCPP_DIR}/ggml")
apply_local_patch("${CMAKE_CURRENT_LIST_DIR}/stable-diffusion.cpp-cut-reuse.patch" "${SDCPP_DIR}")

# Upload aligned, unchanged tensor data directly from the live mapping.
apply_local_patch("${CMAKE_CURRENT_LIST_DIR}/stable-diffusion.cpp-mapped-upload.patch" "${SDCPP_DIR}")
