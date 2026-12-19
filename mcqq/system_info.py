"""Read-only host details for /机器状态情报."""
import os
import platform
import shutil
import time
import tomllib
from importlib.metadata import PackageNotFoundError, version
from pathlib import Path


def framework_version():
    try:
        release = version("mcqq-bridge")
    except PackageNotFoundError:
        try:
            with (Path(__file__).resolve().parents[1] / "pyproject.toml").open("rb") as manifest:
                release = tomllib.load(manifest)["project"]["version"]
        except (OSError, KeyError, tomllib.TOMLDecodeError):
            return "未知"
    return ".".join(release.split(".")[:2])


FRAMEWORK_VERSION = framework_version()


def format_system_info(os_name, uptime_seconds, total_kib, available_kib, bridge_version, master_version,
                       astrbot_version="暂不可用", afterglow_version="暂不可用"):
    days, remaining = divmod(int(uptime_seconds), 86400)
    hours, remaining = divmod(remaining, 3600)
    minutes = remaining // 60
    used_kib = total_kib - available_kib
    return (f"【圣旮旯通用式状态】\n系统：{os_name}"
            f"\n框架版本号：{FRAMEWORK_VERSION}"
            f"\nQQ桥版本：{bridge_version}"
            f"\nMaster版本：{master_version}"
            f"\nAstrBot接入：{astrbot_version}"
            f"\nAfterglow接入：{afterglow_version}"
            f"\n已运作：{days}天{hours}小时{minutes}分钟"
            f"\n记忆体：{used_kib / 1048576:.1f}/{total_kib / 1048576:.1f} GiB"
            f"（{used_kib / total_kib * 100:.0f}%）")


def read_system_info(master_version, astrbot_version="暂不可用", afterglow_version="暂不可用"):
    try:
        os_name = platform.freedesktop_os_release().get("PRETTY_NAME", platform.system())
    except (OSError, AttributeError):
        os_name = platform.system()
    uptime = float(Path("/proc/uptime").read_text().split()[0])
    memory = {}
    for line in Path("/proc/meminfo").read_text().splitlines():
        key, value = line.split(":", 1)
        if key in ("MemTotal", "MemAvailable"):
            memory[key] = int(value.strip().split()[0])
    total, available = memory["MemTotal"], memory["MemAvailable"]
    if total <= 0 or not 0 <= available <= total:
        raise ValueError("invalid host memory")
    commit = os.environ.get("MCQQ_GIT_COMMIT")
    count = os.environ.get("MCQQ_GIT_COMMIT_COUNT")
    version = f"{commit} ({count})" if commit and count else "未知"
    return format_system_info(os_name, uptime, total, available, version, master_version, astrbot_version, afterglow_version)


def cpu_times():
    with Path("/proc/stat").open() as stats:
        fields = stats.readline().split()
    if fields[0] != "cpu" or len(fields) < 9:
        raise ValueError("invalid CPU counters")
    counters = tuple(map(int, fields[1:9]))
    return sum(counters), counters[3] + counters[4]


def read_extra_metrics():
    try:
        first_total, first_idle = cpu_times()
        time.sleep(0.2)
        total, idle = cpu_times()
        elapsed = total - first_total
        idle_elapsed = idle - first_idle
        if elapsed <= 0 or not 0 <= idle_elapsed <= elapsed:
            raise ValueError("invalid CPU sample")
        cpu = f"{100 * (elapsed - idle_elapsed) / elapsed:.1f}%"
    except (OSError, ValueError, IndexError):
        cpu = "暂时无法读取"
    try:
        disk = shutil.disk_usage(Path.home())
        disk_space = f"{disk.free / 1024**3:.1f}/{disk.total / 1024**3:.1f} GiB"
    except OSError:
        disk_space = "暂时无法读取"
    return f"CPU 占用率：{cpu}\n硬碟剩余空间：{disk_space}"
