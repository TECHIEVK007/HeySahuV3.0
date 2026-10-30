Model: sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01 (Apache-2.0)
https://github.com/k2-fsa/sherpa-onnx/releases/download/kws-models/sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01.tar.bz2
Files: encoder-...int8.onnx, decoder-....onnx (fp32), joiner-...int8.onnx, tokens.txt.
encoder sha256 1e721676515bcd42a186979733981213c66c80db680e1cc582dfedf3be76e678

Do not use the "-mobile" tarball's encoders: with sherpa-onnx 1.12-2.0.1 every streaming decode aborts the
process (ONNX Reshape '/downsample/Reshape_1', {17,1,128} -> {8,2,1,128}). Its decoder/joiner/tokens are
identical to these.

keywords.txt is generated from keywords_raw.txt (sherpa-onnx 2.0.1):
  sherpa-onnx-cli text2token --tokens tokens.txt --tokens-type bpe --bpe-model bpe.model keywords_raw.txt keywords.txt
bpe.model is in the model tarball (not bundled; only needed to regenerate).
Boost/threshold are applied at runtime from wake/WakeConfig.kt, keyed by @TAG.
