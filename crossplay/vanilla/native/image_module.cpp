#include <jni.h>
#include <windows.h>
#include <wincodec.h>
#include <wrl/client.h>
#include <cstdint>
#include <vector>

using Microsoft::WRL::ComPtr;

extern "C" JNIEXPORT jintArray JNICALL Java_top_luotiany1_mcqq_crossplay_VanillaImageCodec_decode(JNIEnv* env, jclass, jbyteArray input) {
    try {
    if (!input) return nullptr;
    jsize length = env->GetArrayLength(input);
    if (length < 8 || length > 8 * 1024 * 1024) return nullptr;
    std::vector<BYTE> bytes(length);
    env->GetByteArrayRegion(input, 0, length, reinterpret_cast<jbyte*>(bytes.data()));
    if (env->ExceptionCheck()) return nullptr;
    // GIF disposal and timing remain in the shared animation decoder.
    if (!(bytes[0] == 137 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G')) return nullptr;
    HRESULT initialized = CoInitializeEx(nullptr, COINIT_MULTITHREADED);
    if (FAILED(initialized) && initialized != RPC_E_CHANGED_MODE) return nullptr;
    struct Apartment { HRESULT status; ~Apartment() { if (SUCCEEDED(status)) CoUninitialize(); } } apartment{initialized};
    ComPtr<IWICImagingFactory> factory;
    ComPtr<IWICStream> stream;
    ComPtr<IWICBitmapDecoder> decoder;
    ComPtr<IWICBitmapFrameDecode> frame;
    ComPtr<IWICFormatConverter> converter;
    if (FAILED(CoCreateInstance(CLSID_WICImagingFactory, nullptr, CLSCTX_INPROC_SERVER, IID_PPV_ARGS(&factory))) ||
            FAILED(factory->CreateStream(&stream)) || FAILED(stream->InitializeFromMemory(bytes.data(), length)) ||
            FAILED(factory->CreateDecoderFromStream(stream.Get(), nullptr, WICDecodeMetadataCacheOnDemand, &decoder)) ||
            FAILED(decoder->GetFrame(0, &frame))) return nullptr;
    UINT width = 0, height = 0;
    if (FAILED(frame->GetSize(&width, &height)) || !width || !height || width > 8192 || height > 8192 ||
            static_cast<std::uint64_t>(width) * height > 16777216) return nullptr;
    if (FAILED(factory->CreateFormatConverter(&converter)) || FAILED(converter->Initialize(frame.Get(), GUID_WICPixelFormat32bppBGRA,
            WICBitmapDitherTypeNone, nullptr, 0, WICBitmapPaletteTypeCustom))) return nullptr;
    std::vector<jint> pixels(static_cast<size_t>(width) * height + 2);
    pixels[0] = width; pixels[1] = height;
    if (FAILED(converter->CopyPixels(nullptr, width * 4, width * height * 4, reinterpret_cast<BYTE*>(pixels.data() + 2)))) return nullptr;
    jintArray result = env->NewIntArray(static_cast<jsize>(pixels.size()));
    if (result) env->SetIntArrayRegion(result, 0, static_cast<jsize>(pixels.size()), pixels.data());
    return result;
    } catch (const std::bad_alloc&) {
        jclass error=env->FindClass("java/lang/OutOfMemoryError");
        if(error) { env->ThrowNew(error,"Native image allocation failed"); env->DeleteLocalRef(error); }
        return nullptr;
    } catch (...) { return nullptr; }
}
