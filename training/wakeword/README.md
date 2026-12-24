# Training a custom wake-word model

Story #12: replace the stock "alexa" model (`app/src/main/assets/wakeword/alexa_v0.1.onnx`,
openWakeWord's pretrained model, CC BY-NC-SA 4.0 - see that directory's `NOTICE.md`) with one
trained on our own phrase, "Hey Atom" (confirmed with Aditya). See
`app/src/main/assets/wakeword/NOTICE.md` for why training on the same datasets the stock models
use means this doesn't obviously clear their license either - it should be treated with the same
caution, not assumed to be ours free and clear.

This can't run in CI or on the Mac used for everything else in this repo - it needs a GPU and
downloads tens of GB of audio datasets. It's designed to run in Google Colab instead.

## Repeatable process

1. Upload `train_hey_atom.ipynb` to Google Colab (or open it directly from this repo if it's
   pushed somewhere Colab can read, e.g. via GitHub's "Open in Colab" flow).
2. **Runtime -> Change runtime type -> GPU** (T4 is enough; a faster GPU/TPU just finishes
   sooner). The automated training pipeline only supports Linux, which Colab's runtime is.
3. Run every cell top to bottom. Expect roughly:
   - A few minutes to install dependencies.
   - 10-20 minutes to download the background/RIR/validation datasets.
   - ~10 minutes to generate the "hey atom" TTS clips (openWakeWord's own estimate on a free
     Colab T4, at this notebook's sample counts).
   - The actual training step (`--train_model`) is the slow one - it runs three learning-rate
     passes over the full dataset; expect anywhere from tens of minutes to a few hours depending
     on which GPU Colab assigns.
4. The last two cells collect the results into `./results` and download them as
   `hey_atom_results.zip`: the trained `hey_atom.onnx`, plus a few generated positive test clips
   (for a Kotlin test, mirroring `WakeWordDetectorTest`'s existing `alexa_test.wav`).
5. Copy the three numbers `train.py` logs at the end of the training step (`Final Model
   Accuracy`, `Final Model Recall`, `Final Model False Positives per Hour`) into story #12.
6. Optionally run the notebook's last cell (upload `alexa_v0.1.onnx` first) to get the stock
   model's own false-positive-per-hour on the exact same validation set, for a direct comparison
   number alongside the new model's.

## Once you have `hey_atom_results.zip`

Hand it back and the rest continues as a normal story: `hey_atom.onnx` gets added alongside
(not instead of, until it's verified) the stock model under
`app/src/main/assets/wakeword/`, a new `WakeWordDetectorHeyAtomTest` mirrors
`WakeWordDetectorTest` using the downloaded positive clip (and the existing
`hey_mycroft_test.wav` as the negative-phrase check), and `CaptureService`'s wiring switches
over once that test and a live on-device check both pass.

## Re-running / tuning

- `config["steps"]` is set to 10000 in the notebook, not openWakeWord's own YAML default of
  50000, to keep a first pass reasonably quick. Bump it if Colab time/quota allows and the
  reported recall/false-positive numbers aren't good enough.
- If live testing turns up specific false-positive phrases, add them to
  `config["custom_negative_phrases"]` and re-run from the config cell onward.
- Everything here is adapted from openWakeWord's own
  `notebooks/automatic_model_training.ipynb` and `examples/custom_model.yml`
  (github.com/dscripka/openWakeWord) - re-diff against those directly if upstream changes this
  process later.
