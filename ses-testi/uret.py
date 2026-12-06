"""Ses testi: aynı Türkçe cümleleri farklı açık kaynak motorlarla seslendirir.

Kullanım: python ses-testi/uret.py <motor>
Çıktı:    cikti/<ses-kimligi>/<NN>.wav
"""
import os
import sys
import traceback

KOK = os.path.dirname(os.path.abspath(__file__))
CUMLELER = [s.strip() for s in open(os.path.join(KOK, "cumleler.txt"), encoding="utf-8") if s.strip()]
CIKTI = "cikti"


def kaydet_dongusu(ses_kimligi, uret):
    """uret(metin, yol) her cümle için çağrılır; bir cümle hata verirse diğerleri sürer."""
    klasor = os.path.join(CIKTI, ses_kimligi)
    os.makedirs(klasor, exist_ok=True)
    basarili = 0
    for i, metin in enumerate(CUMLELER, 1):
        yol = os.path.join(klasor, f"{i:02d}.wav")
        try:
            uret(metin, yol)
            basarili += 1
            print(f"[{ses_kimligi}] {i:02d} tamam: {metin}", flush=True)
        except Exception:
            print(f"[{ses_kimligi}] {i:02d} HATA: {metin}", flush=True)
            traceback.print_exc()
    print(f"[{ses_kimligi}] {basarili}/{len(CUMLELER)} cümle üretildi", flush=True)


def yazgi():
    import soundfile as sf
    from yazgi_tts import YazgiTTS, RATE

    tts = YazgiTTS()
    for ses in ["male-01", "male-02", "male-03", "male-04",
                "female-01", "female-02", "female-03", "female-04"]:
        kaydet_dongusu(f"yazgi-{ses}", lambda m, y, s=ses: sf.write(y, tts.say(m, voice=s), RATE))


def chatterbox():
    import torchaudio as ta
    from chatterbox.mtl_tts import ChatterboxMultilingualTTS

    model = ChatterboxMultilingualTTS.from_pretrained(device="cpu")
    kaydet_dongusu("chatterbox", lambda m, y: ta.save(y, model.generate(m, language_id="tr"), model.sr))


def piper():
    import glob
    import wave
    from piper_tts import PiperVoice

    for model in sorted(glob.glob("piper-sesler/*.onnx")):
        ad = os.path.basename(model)[len("tr_TR-"):-len(".onnx")]
        ses = PiperVoice.load(model)

        def uret(metin, yol, ses=ses):
            with wave.open(yol, "wb") as wf:
                ses.synthesize_wav(metin, wf)

        kaydet_dongusu(f"piper-{ad}", uret)


def okur():
    import subprocess

    def uret(metin, yol):
        subprocess.run(["okur", "say", metin, "--model", "okur-model", "--out", yol], check=True)

    kaydet_dongusu("okur", uret)


if __name__ == "__main__":
    {"yazgi": yazgi, "chatterbox": chatterbox, "piper": piper, "okur": okur}[sys.argv[1]]()
