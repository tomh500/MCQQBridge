#include <NinaUI>
#include <windows.h>
#include <shlobj.h>
#include <sddl.h>
#include <algorithm>
#include <atomic>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <memory>
#include <span>
#include <sstream>
#include <stdexcept>
#include <string>
#include <thread>
#include <vector>

namespace ui = NinaUI;
namespace fs = std::filesystem;
namespace {
struct Handle {
    HANDLE value = nullptr;
    Handle() = default;
    explicit Handle(HANDLE handle) : value(handle) {}
    ~Handle() { if (value && value != INVALID_HANDLE_VALUE) CloseHandle(value); }
    Handle(const Handle&) = delete;
    Handle& operator=(const Handle&) = delete;
};

std::wstring wide(const std::string& text) {
    int size = MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, text.data(), static_cast<int>(text.size()), nullptr, 0);
    if (!size && !text.empty()) throw std::runtime_error("Invalid UTF-8 payload path");
    std::wstring result(size, L'\0');
    MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, text.data(), static_cast<int>(text.size()), result.data(), size);
    return result;
}

struct BundleReader {
    std::span<const unsigned char> data;
    std::size_t position = 0;
    std::span<const unsigned char> take(std::size_t size) {
        if (size > data.size() - position) throw std::runtime_error("Corrupted embedded payload");
        auto value = data.subspan(position, size);
        position += size;
        return value;
    }
    template<class T> T number() {
        T value;
        auto bytes = take(sizeof(T));
        std::memcpy(&value, bytes.data(), sizeof(T));
        return value;
    }
};

void no_reparse(const fs::path& path) {
    DWORD flags = GetFileAttributesW(path.c_str());
    if (flags != INVALID_FILE_ATTRIBUTES && (flags & FILE_ATTRIBUTE_REPARSE_POINT))
        throw std::runtime_error("Cache path must not be a junction or symbolic link");
}

fs::path cache_root(const std::wstring& payload_id) {
    PWSTR raw = nullptr;
    if (SHGetKnownFolderPath(FOLDERID_LocalAppData, 0, nullptr, &raw) != S_OK)
        throw std::runtime_error("Local app data directory unavailable");
    fs::path local(raw);
    CoTaskMemFree(raw);
    Handle token;
    if (!OpenProcessToken(GetCurrentProcess(), TOKEN_QUERY, &token.value)) throw std::runtime_error("User token unavailable");
    DWORD size = 0;
    GetTokenInformation(token.value, TokenUser, nullptr, 0, &size);
    std::vector<unsigned char> buffer(size);
    if (!GetTokenInformation(token.value, TokenUser, buffer.data(), size, &size)) throw std::runtime_error("User identity unavailable");
    LPWSTR sid = nullptr;
    if (!ConvertSidToStringSidW(reinterpret_cast<TOKEN_USER*>(buffer.data())->User.Sid, &sid))
        throw std::runtime_error("User SID unavailable");
    std::wstring acl = L"D:P(A;OICI;FA;;;SY)(A;OICI;FA;;;" + std::wstring(sid) + L")";
    LocalFree(sid);
    PSECURITY_DESCRIPTOR descriptor = nullptr;
    if (!ConvertStringSecurityDescriptorToSecurityDescriptorW(acl.c_str(), SDDL_REVISION_1, &descriptor, nullptr))
        throw std::runtime_error("Private cache permissions unavailable");
    SECURITY_ATTRIBUTES attributes{sizeof(SECURITY_ATTRIBUTES), descriptor, FALSE};
    auto base = local / L"VanillaMaster";
    auto version = base / L"0.3.0";
    auto root = version / payload_id;
    bool success = true;
    for (const auto& path : {base, version, root}) {
        no_reparse(path);
        if (!CreateDirectoryW(path.c_str(), &attributes) && GetLastError() != ERROR_ALREADY_EXISTS) success = false;
    }
    LocalFree(descriptor);
    if (!success) throw std::runtime_error("Unable to create private cache");
    return root;
}

fs::path extract_payload() {
    Handle mutex(CreateMutexW(nullptr, FALSE, L"Local\\VanillaMaster-0.3.0-payload"));
    if (!mutex.value) throw std::runtime_error("Cache lock unavailable");
    DWORD waited = WaitForSingleObject(mutex.value, 30000);
    if (waited != WAIT_OBJECT_0 && waited != WAIT_ABANDONED) throw std::runtime_error("Another injector is preparing its payload");
    struct Unlock { HANDLE handle; ~Unlock() { ReleaseMutex(handle); } } unlock{mutex.value};
    auto module = GetModuleHandleW(nullptr);
    auto hash_resource = FindResourceW(module, MAKEINTRESOURCEW(102), MAKEINTRESOURCEW(10));
    auto hash_loaded = LoadResource(module, hash_resource);
    auto* hash_data = static_cast<const char*>(LockResource(hash_loaded));
    if (!hash_data || SizeofResource(module, hash_resource) != 64) throw std::runtime_error("Embedded build identity missing");
    std::string identity(hash_data, 64);
    if (identity.find_first_not_of("0123456789abcdef") != std::string::npos) throw std::runtime_error("Invalid embedded build identity");
    auto root = cache_root(wide(identity));
    auto resource = FindResourceW(module, MAKEINTRESOURCEW(101), MAKEINTRESOURCEW(10));
    if (!resource) throw std::runtime_error("Embedded payload missing");
    auto loaded = LoadResource(module, resource);
    auto* bytes = static_cast<const unsigned char*>(LockResource(loaded));
    if (!bytes) throw std::runtime_error("Embedded payload unreadable");
    BundleReader reader{{bytes, SizeofResource(module, resource)}};
    if (reader.number<std::uint32_t>() != 0x564d4232) throw std::runtime_error("Unsupported embedded payload");
    auto count = reader.number<std::uint32_t>();
    if (count == 0 || count > 4096) throw std::runtime_error("Invalid embedded file count");
    for (std::uint32_t index = 0; index < count; ++index) {
        auto length = reader.number<std::uint32_t>();
        if (!length || length > 2048) throw std::runtime_error("Invalid embedded filename");
        auto name_data = reader.take(length);
        std::string name(reinterpret_cast<const char*>(name_data.data()), name_data.size());
        if (name.find_first_of(":\\") != std::string::npos || name.front() == '/' || name.find('\0') != std::string::npos)
            throw std::runtime_error("Unsafe embedded filename");
        fs::path relative(wide(name));
        for (const auto& component : relative) {
            if (component == L".." || component == L"." || component.empty()) throw std::runtime_error("Unsafe embedded path");
        }
        auto content_size = reader.number<std::uint64_t>();
        if (content_size > 1024ULL * 1024 * 1024) throw std::runtime_error("Embedded file too large");
        auto content = reader.take(static_cast<std::size_t>(content_size));
        fs::path parent = root;
        for (const auto& component : relative.parent_path()) {
            parent /= component;
            no_reparse(parent);
            if (!CreateDirectoryW(parent.c_str(), nullptr) && GetLastError() != ERROR_ALREADY_EXISTS)
                throw std::runtime_error("Unable to create payload directory");
        }
        auto path = root / relative;
        no_reparse(path);
        if (fs::exists(path)) {
            if (fs::file_size(path) != content.size()) throw std::runtime_error("Cached payload differs from embedded files");
            std::ifstream file(path, std::ios::binary);
            std::vector<char> block(65536);
            std::size_t offset = 0;
            while (offset < content.size()) {
                auto amount = std::min(block.size(), content.size() - offset);
                file.read(block.data(), static_cast<std::streamsize>(amount));
                if (static_cast<std::size_t>(file.gcount()) != amount || std::memcmp(block.data(), content.data() + offset, amount) != 0)
                    throw std::runtime_error("Cached payload integrity check failed");
                offset += amount;
            }
        } else {
            Handle file(CreateFileW(path.c_str(), GENERIC_WRITE, 0, nullptr, CREATE_NEW, FILE_ATTRIBUTE_NORMAL, nullptr));
            if (file.value == INVALID_HANDLE_VALUE) throw std::runtime_error("Unable to extract embedded file");
            DWORD written = 0;
            if (!WriteFile(file.value, content.data(), static_cast<DWORD>(content.size()), &written, nullptr) || written != content.size())
                throw std::runtime_error("Embedded file write failed");
        }
    }
    if (reader.position != reader.data.size()) throw std::runtime_error("Unexpected embedded payload trailer");
    return root;
}

std::wstring quote(const std::wstring& value) {
    std::wstring result = L"\"";
    std::size_t slashes = 0;
    for (wchar_t c : value) {
        if (c == L'\\') { ++slashes; continue; }
        if (c == L'\"') result.append(slashes * 2 + 1, L'\\');
        else result.append(slashes, L'\\');
        slashes = 0;
        result += c;
    }
    result.append(slashes * 2, L'\\');
    return result + L'\"';
}

std::string helper(const fs::path& root, const std::vector<std::wstring>& arguments) {
    auto java = root / L"runtime/bin/java.exe";
    std::vector<std::wstring> args{java.wstring(), L"--add-modules", L"jdk.attach", L"-Dfile.encoding=UTF-8",
        L"-Dstdout.encoding=UTF-8", L"-Dstderr.encoding=UTF-8", L"-cp", (root / L"VanillaAttach.jar").wstring(),
        L"top.luotiany1.mcqq.vanilla.AttachMain"};
    args.insert(args.end(), arguments.begin(), arguments.end());
    std::wstring command;
    for (const auto& argument : args) { if (!command.empty()) command += L' '; command += quote(argument); }
    SECURITY_ATTRIBUTES security{sizeof(SECURITY_ATTRIBUTES), nullptr, TRUE};
    Handle read_pipe, write_pipe;
    if (!CreatePipe(&read_pipe.value, &write_pipe.value, &security, 0) ||
            !SetHandleInformation(read_pipe.value, HANDLE_FLAG_INHERIT, 0)) throw std::runtime_error("Helper pipe unavailable");
    Handle input(CreateFileW(L"NUL", GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE, &security, OPEN_EXISTING, 0, nullptr));
    STARTUPINFOEXW startup{};
    startup.StartupInfo.cb = sizeof(startup);
    startup.StartupInfo.dwFlags = STARTF_USESTDHANDLES;
    startup.StartupInfo.hStdInput = input.value;
    startup.StartupInfo.hStdOutput = write_pipe.value;
    startup.StartupInfo.hStdError = write_pipe.value;
    SIZE_T attribute_size = 0;
    InitializeProcThreadAttributeList(nullptr, 1, 0, &attribute_size);
    std::vector<unsigned char> attributes(attribute_size);
    startup.lpAttributeList = reinterpret_cast<LPPROC_THREAD_ATTRIBUTE_LIST>(attributes.data());
    if (!InitializeProcThreadAttributeList(startup.lpAttributeList, 1, 0, &attribute_size)) throw std::runtime_error("Helper attributes unavailable");
    struct AttributeCleanup { LPPROC_THREAD_ATTRIBUTE_LIST list; ~AttributeCleanup() { DeleteProcThreadAttributeList(list); } } cleanup{startup.lpAttributeList};
    HANDLE inherited[]{input.value, write_pipe.value};
    if (!UpdateProcThreadAttribute(startup.lpAttributeList, 0, PROC_THREAD_ATTRIBUTE_HANDLE_LIST, inherited, sizeof(inherited), nullptr, nullptr))
        throw std::runtime_error("Helper handle list unavailable");
    PROCESS_INFORMATION process{};
    if (!CreateProcessW(java.c_str(), command.data(), nullptr, nullptr, TRUE, CREATE_NO_WINDOW | EXTENDED_STARTUPINFO_PRESENT,
            nullptr, root.c_str(), &startup.StartupInfo, &process)) throw std::runtime_error("Unable to start embedded Java helper");
    Handle child(process.hProcess), child_thread(process.hThread);
    CloseHandle(write_pipe.value);
    write_pipe.value = nullptr;
    std::string output;
    ULONGLONG started = GetTickCount64();
    for (;;) {
        DWORD available = 0;
        while (PeekNamedPipe(read_pipe.value, nullptr, 0, nullptr, &available, nullptr) && available) {
            char block[4096];
            DWORD amount = 0;
            if (!ReadFile(read_pipe.value, block, std::min<DWORD>(available, sizeof(block)), &amount, nullptr)) break;
            if (output.size() + amount <= 65536) output.append(block, amount);
        }
        if (WaitForSingleObject(child.value, 30) == WAIT_OBJECT_0) {
            DWORD left = 0;
            if (!PeekNamedPipe(read_pipe.value, nullptr, 0, nullptr, &left, nullptr) || !left) break;
        }
        if (GetTickCount64() - started > 45000) {
            TerminateProcess(child.value, 2);
            throw std::runtime_error("JVM attach helper timed out; game was not terminated");
        }
    }
    return output;
}

ui::WidgetOptions widget(std::string text, int x, int y, int width, int height = 28) {
    ui::WidgetOptions options;
    options.text = std::move(text);
    options.position = {x, y};
    options.size = {width, height};
    return options;
}

int run_ui(bool verify_ui = false) {
    ui::init();
    try {
        {
            ui::WindowOptions options;
            options.title = "VanillaMaster 0.3.0";
            options.size = {560, 354};
            options.resizable = false;
            auto window = ui::create_window(options);
            auto heading = ui::create_label(window, widget("原版 Minecraft 26.2–26.4.1 · Windows x64", 20, 18, 520));
            auto prompt = ui::create_label(window, widget("选择你已启动的原版客户端", 20, 48, 420));
            auto clients = ui::create_combo_box(window, widget("", 20, 78, 394, 30));
            auto refresh = ui::create_button(window, widget("刷新", 426, 78, 114, 30));
            auto mods = ui::create_button(window, widget("可用 mods 列表 ▾", 20, 122, 150, 30));
            auto selected = ui::create_label(window, widget("已选：游戏内语音", 184, 126, 350));
            auto voice = ui::create_check_box(window, widget("游戏内语音 · GalVoice", 30, 164, 490));
            voice.checked(true);
            auto description = ui::create_label(window, widget("按住鼠标键 4 发言；V 或 /galvoice 打开设置。\n默认按键、设备设置和语音范围与 Fabric 版一致。", 30, 198, 500, 42));
            ui::set_visible(voice, false);
            ui::set_visible(description, false);
            auto status = ui::create_label(window, widget("正在准备内嵌组件并查找客户端…", 20, 250, 520, 42));
            auto inject = ui::create_button(window, widget("注入", 420, 304, 120, 32));
            bool expanded = false;
            std::vector<std::string> pids;
            std::jthread worker;
            auto alive = std::make_shared<std::atomic<bool>>(true);
            auto busy = [&](bool value) {
                ui::set_enabled(refresh, !value);
                ui::set_enabled(mods, !value);
                ui::set_enabled(voice, !value);
                ui::set_enabled(clients, !value);
                ui::set_enabled(inject, !value && !pids.empty());
            };
            mods.on_click([&] {
                expanded = !expanded;
                ui::set_visible(voice, expanded);
                ui::set_visible(description, expanded);
                ui::set_text(mods, expanded ? "可用 mods 列表 ▴" : "可用 mods 列表 ▾");
            });
            voice.on_click([&] { ui::set_text(selected, voice.checked() ? "已选：游戏内语音" : "已选：仅事件桥"); });
            auto launch = [&](bool attaching) {
                int index = ui::get_value(clients);
                if (attaching && (index < 0 || static_cast<std::size_t>(index) >= pids.size())) return;
                std::string pid = attaching ? pids[index] : "";
                bool enable_voice = voice.checked();
                busy(true);
                ui::set_text(status, attaching ? "正在接入所选客户端，等待游戏确认…" : "正在准备内嵌组件并查找客户端…");
                worker = std::jthread([&, pid, enable_voice, attaching, alive] {
                    std::string output;
                    try {
                        auto root = extract_payload();
                        output = helper(root, attaching ? std::vector<std::wstring>{L"attach", wide(pid), enable_voice ? L"1" : L"0"}
                                                       : std::vector<std::wstring>{L"list"});
                    } catch (const std::exception& failure) { output = "LOCAL_ERROR\t" + std::string(failure.what()); }
                    ui::post_to_ui([&, output = std::move(output), attaching, alive] {
                        if (!alive->load()) return;
                        if (!attaching) {
                            pids.clear();
                            std::vector<std::string> names;
                            std::istringstream lines(output);
                            for (std::string line; std::getline(lines, line);) {
                                if (!line.starts_with("CLIENT\t")) continue;
                                auto id = line.substr(7);
                                id.erase(std::remove(id.begin(), id.end(), '\r'), id.end());
                                if (id.empty() || id.find_first_not_of("0123456789") != std::string::npos) continue;
                                pids.push_back(id);
                                names.push_back("Minecraft · PID " + id);
                            }
                            ui::set_items(clients, names);
                            if (!pids.empty()) ui::set_value(clients, 0);
                            ui::set_text(status, pids.empty() ? "未找到可接入的原版客户端。请先启动游戏，再点刷新。" : "选择客户端和所需 mod，然后点击注入。");
                        }
                        if (output.find("OK\t") != std::string::npos) ui::set_text(status, "接入成功。可在游戏内使用所选功能。");
                        else if (output.find("ALREADY\t") != std::string::npos) ui::set_text(status, "该客户端已接入。更换 mod 选择需重启游戏后再接入。");
                        else if (output.find("ERROR\t") != std::string::npos) ui::set_text(status, "接入失败：" + output.substr(output.find("ERROR\t") + 6, 240) + "\n请确认是 Java 25 原版客户端且允许 JVM 动态接入。");
                        busy(false);
                        if (verify_ui) ui::quit();
                    });
                });
            };
            refresh.on_click([&] { launch(false); });
            inject.on_click([&] { launch(true); });
            window.on_close([&] { alive->store(false); });
            launch(false);
            if (!verify_ui) ui::show(window);
            ui::run();
            alive->store(false);
            if (worker.joinable()) worker.join();
        }
        ui::shutdown();
        return 0;
    } catch (...) { ui::shutdown(); throw; }
}
}

int WINAPI wWinMain(HINSTANCE, HINSTANCE, PWSTR command, int) {
    try {
        if (std::wstring(command) == L"--verify-payload") {
            auto root = extract_payload();
            auto output = helper(root, {L"list"});
            if (output.find("ERROR\t") != std::string::npos) return 3;
            return 0;
        }
        return run_ui(std::wstring(command) == L"--verify-ui");
    } catch (const std::exception& failure) {
        if (std::wstring(command).starts_with(L"--verify-")) return 2;
        MessageBoxW(nullptr, wide(failure.what()).c_str(), L"VanillaMaster", MB_OK | MB_ICONERROR);
        return 1;
    }
}
