Model: sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01-mobile (Apache-2.0)
https://github.com/k2-fsa/sherpa-onnx/releases/download/kws-models/sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01-mobile.tar.bz2

keywords.txt is generated from keywords_raw.txt (sherpa-onnx 2.0.1):
  sherpa-onnx-cli text2token --tokens tokens.txt --tokens-type bpe --bpe-model bpe.model keywords_raw.txt keywords.txt
bpe.model is in the model tarball (not bundled; only needed to regenerate).
Boost/threshold are applied at runtime from wake/WakeConfig.kt, keyed by @TAG.
