"""Sabit komut seslerini yazgı-tts-1 female-01 ile üretir ve denetler.

Her parça için bir kayıt üretilir, Whisper ile geri yazıya çevrilip beklenen
metinle karşılaştırılır; süre ya da metin şüpheliyse yeni kayıt denenir (en çok
DENEME kez) ve en iyisi seçilir. Sessizlik kırpılır, ses düzeyi eşitlenir.

Kullanım: python ses-uretim/uret.py <parça no> <parça sayısı>
Çıktı:    cikti/wav/pNNN.wav, cikti/rapor-<no>.tsv
"""
import inspect
import json
import os
import re
import sys
import time

import numpy as np
import soundfile as sf

KOK = os.path.dirname(os.path.abspath(__file__))
SES = os.environ.get("SES", "female-01")
DENEME = 4
# LISTE: başka bir liste (ör. yol adları); ONEK: dosya adı öneki; SINIR: saniye cinsinden süre sınırı
LISTE = os.environ.get("LISTE") or os.path.join(KOK, "parcalar.txt")
ONEK = os.environ.get("ONEK", "p")
GENISLIK = 3 if ONEK == "p" else 5
SINIR = float(os.environ.get("SINIR", "0"))
DENEME = int(os.environ.get("DENEME", DENEME))
PARCALAR = [s.rstrip("\n").split("\t")[:2] for s in open(LISTE, encoding="utf-8") if s.strip()]


def tr_kucuk(s):
    return s.replace("I", "ı").replace("İ", "i").lower()


def sayi_yazi(m):
    from num2words import num2words
    return " " + num2words(int(m.group(0)), lang="tr") + " "


def sade(s):
    s = re.sub(r"\d+", sayi_yazi, s)
    s = tr_kucuk(s)
    s = re.sub(r"[^a-zçğıöşü]", "", s)
    return s


def cer(a, b):
    if not a:
        return 1.0
    onceki = list(range(len(b) + 1))
    for i, ca in enumerate(a, 1):
        su = [i]
        for j, cb in enumerate(b, 1):
            su.append(min(onceki[j] + 1, su[j - 1] + 1, onceki[j - 1] + (ca != cb)))
        onceki = su
    return onceki[-1] / len(a)


def kirp_esitle(x, sr):
    x = x.astype(np.float32)
    if x.ndim > 1:
        x = x.mean(axis=1)
    k = int(sr * 0.01)
    n = len(x) // k
    if n == 0:
        return x
    enerji = np.sqrt((x[: n * k].reshape(n, k) ** 2).mean(axis=1) + 1e-12)
    db = 20 * np.log10(enerji)
    esik = db.max() - 38
    acik = np.where(db > esik)[0]
    if len(acik) == 0:
        return x
    bas = max(0, (acik[0] - 3) * k)
    son = min(len(x), (acik[-1] + 5) * k)
    x = x[bas:son]
    # Konuşulan bölümün etkin değeri -19 dBFS, tepe en çok -1 dBFS
    ses = x[np.abs(x) > 10 ** (-40 / 20) * np.abs(x).max()]
    rms = np.sqrt((ses ** 2).mean()) if len(ses) else 1.0
    x = x * (10 ** (-19 / 20) / max(rms, 1e-6))
    tepe = np.abs(x).max()
    if tepe > 0.89:
        x = x * (0.89 / tepe)
    # Kısa yumuşak giriş/çıkış (tık sesi olmasın)
    f = min(len(x) // 4, int(sr * 0.008))
    if f > 0:
        x[:f] *= np.linspace(0, 1, f)
        x[-f:] *= np.linspace(1, 0, f)
    return x


def main():
    no, sayi = int(sys.argv[1]), int(sys.argv[2])
    import torch
    from yazgi_tts import YazgiTTS, RATE
    from faster_whisper import WhisperModel

    tts = YazgiTTS()
    print("say imzası:", inspect.signature(tts.say), flush=True)
    whisper = WhisperModel("medium", device="cpu", compute_type="int8")

    os.makedirs("cikti/wav", exist_ok=True)
    rapor = []
    basla = time.time()
    for i, (anahtar, metin) in enumerate(PARCALAR):
        if i % sayi != no:
            continue
        if SINIR and time.time() - basla > SINIR:
            print(f"Süre sınırı: {i}. parçada durdu", flush=True)
            break
        hedef = sade(metin)
        beklenen = max(0.5, len(hedef) * 0.075)
        en_iyi = None
        for d in range(DENEME):
            torch.manual_seed(1000 * d + i)
            t0 = time.time()
            try:
                ham = np.asarray(tts.say(metin, voice=SES))
            except Exception as e:
                print(f"{i:03d} deneme {d} HATA {e}", flush=True)
                continue
            x = kirp_esitle(ham, RATE)
            sure = len(x) / RATE
            parcalar, _ = whisper.transcribe(x, language="tr", beam_size=3, condition_on_previous_text=False,
                                             vad_filter=False)
            duyulan = " ".join(p.text for p in parcalar).strip()
            c = cer(hedef, sade(duyulan))
            oran = sure / beklenen
            ceza = c + (max(0.0, oran - 1.9) * 0.5) + (max(0.0, 0.45 - oran) * 0.5)
            print(f"{i:03d}.{d} {sure:4.2f}s oran {oran:.2f} cer {c:.3f} ({time.time() - t0:.1f}s) "
                  f"{metin} -> {duyulan}", flush=True)
            if en_iyi is None or ceza < en_iyi[0]:
                en_iyi = (ceza, x, duyulan, c, sure, d)
            if c <= 0.04 and 0.45 <= oran <= 1.9:
                break
        if en_iyi is None:
            rapor.append((i, anahtar, "YOK", "", "", "", ""))
            continue
        ceza, x, duyulan, c, sure, d = en_iyi
        sf.write(f"cikti/wav/{ONEK}{i:0{GENISLIK}d}.wav", x, RATE, subtype="PCM_16")
        rapor.append((i, anahtar, f"{c:.3f}", f"{sure:.2f}", str(d + 1), duyulan, "ŞÜPHELİ" if ceza > 0.08 else ""))
    with open(f"cikti/rapor-{no}.tsv", "w", encoding="utf-8") as f:
        for r in rapor:
            f.write("\t".join(str(v) for v in r) + "\n")
    print(json.dumps({"parca": no, "uretilen": len(rapor), "supheli": sum(1 for r in rapor if r[-1])}))


if __name__ == "__main__":
    main()
