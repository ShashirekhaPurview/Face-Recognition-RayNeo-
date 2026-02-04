import os
import tarfile
import urllib.request
import paddle2onnx
from onnxruntime.quantization import quantize_dynamic, QuantType

# --- CONFIGURATION ---
# We use PaddleOCR v4 Mobile (Best balance of size vs. handwriting accuracy)
URLS = {
    "det": "https://paddleocr.bj.bcebos.com/PP-OCRv4/mobile/en_PP-OCRv4_mobile_det_infer.tar",
    "rec": "https://paddleocr.bj.bcebos.com/PP-OCRv4/mobile/en_PP-OCRv4_mobile_rec_infer.tar",
    "dict": "https://raw.githubusercontent.com/PaddlePaddle/PaddleOCR/main/ppocr/utils/en_dict.txt"
}

def download_and_extract(url, save_name):
    print(f"⬇️ Downloading {save_name}...")
    tar_name = save_name + ".tar"
    urllib.request.urlretrieve(url, tar_name)
    
    if url.endswith(".tar"):
        print(f"📦 Extracting {tar_name}...")
        with tarfile.open(tar_name) as tar:
            tar.extractall()
    print("✅ Done.")

def convert_to_onnx(model_dir, save_file, input_shape_dict):
    print(f"🔄 Converting {model_dir} to ONNX...")
    # Using os.system to call the CLI tool which is often more stable for this specific task
    cmd = (
        f"paddle2onnx --model_dir {model_dir} "
        f"--model_filename inference.pdmodel "
        f"--params_filename inference.pdiparams "
        f"--save_file {save_file} "
        f"--opset_version 11 "
        f"--enable_onnx_checker True "
        f"--input_shape_dict \"{input_shape_dict}\""
    )
    os.system(cmd)

def quantize_model(input_model, output_model):
    print(f"📉 Quantizing {input_model} to INT8 (for Battery Life)...")
    quantize_dynamic(
        model_input=input_model,
        model_output=output_model,
        weight_type=QuantType.QUInt8 
    )
    print(f"✨ Saved: {output_model}")

def main():
    # 1. Download Dictionary (Vocab)
    urllib.request.urlretrieve(URLS["dict"], "en_dict.txt")
    print("✅ Vocabulary saved as en_dict.txt")

    # 2. Process Detection Model
    download_and_extract(URLS["det"], "det_model")
    # Dynamic shape for detection: [batch, channel, height, width]
    convert_to_onnx("./en_PP-OCRv4_mobile_det_infer", "det.onnx", "{'x':[-1,3,-1,-1]}")
    quantize_model("det.onnx", "det_int8.onnx")

    # 3. Process Recognition Model
    download_and_extract(URLS["rec"], "rec_model")
    # Dynamic width for handwriting: Height fixed at 32, Width dynamic
    convert_to_onnx("./en_PP-OCRv4_mobile_rec_infer", "rec.onnx", "{'x':[-1,3,32,-1]}")
    quantize_model("rec.onnx", "rec_int8.onnx")

    print("\n🎉 SUCCESS! You now have the 3 files needed for Android:")
    print("   1. det_int8.onnx (Text Detection)")
    print("   2. rec_int8.onnx (Handwriting Recognition)")
    print("   3. en_dict.txt (Vocabulary)")

if __name__ == "__main__":
    main()