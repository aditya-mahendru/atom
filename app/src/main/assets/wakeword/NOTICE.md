# Wake word model attribution

- `melspectrogram.onnx`, `embedding_model.onnx`, `alexa_v0.1.onnx`: from
  [openWakeWord](https://github.com/dscripka/openWakeWord) v0.5.1 (dscripka), used unmodified.
  `embedding_model.onnx` re-implements Google's `speech_embedding` model
  (https://tfhub.dev/google/speech_embedding/1).
- `hey_atom.onnx`: custom-trained for this project (story #12,
  `training/wakeword/train_hey_atom.ipynb`), using the same shared `melspectrogram.onnx`/
  `embedding_model.onnx` front-end above and openWakeWord's own `train.py` pipeline - including
  its standard negative-example/false-positive-validation feature sets (AudioSet, ACAV100M) and
  FMA background audio for augmentation, the same data the stock models were trained against.
  Training it ourselves doesn't obviously clear the NC restriction below, since those negative/
  background datasets are the same ones carrying it - treat this model under the same caution
  until that's actually reviewed, not as a clean replacement.

**License: CC BY-NC-SA 4.0** (non-commercial), separate from openWakeWord's own Apache-2.0
code license - per the project's README: "All of the included pre-trained models are licensed
under the Creative Commons Attribution-NonCommercial-ShareAlike 4.0 International license due
to the inclusion of datasets with unknown or restrictive licensing as part of the training data."
https://creativecommons.org/licenses/by-nc-sa/4.0/

This is fine for Atom's current personal, non-commercial use on Aditya's own phone. It blocks
any future public release or distribution of the app as-is: either get Aditya's explicit sign-off
on the NC terms for that specific release, or replace these with custom-trained models (story 12,
which will have its own, presumably more permissive, license since we'd own the training).
