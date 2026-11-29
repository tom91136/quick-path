#if defined(_WIN32)
#include <windows.h>

int quick_path_statvfs(const char *path, long long *values) {
    ULARGE_INTEGER available;
    ULARGE_INTEGER total;
    ULARGE_INTEGER free;
    DWORD sectors_per_cluster;
    DWORD bytes_per_sector;
    DWORD free_clusters;
    DWORD total_clusters;
    char volume[MAX_PATH];
    if (!GetDiskFreeSpaceExA(path, &available, &total, &free)) return -1;
    if (!GetVolumePathNameA(path, volume, MAX_PATH)) return -1;
    if (!GetDiskFreeSpaceA(volume, &sectors_per_cluster, &bytes_per_sector,
                           &free_clusters, &total_clusters)) return -1;
    values[0] = (long long)sectors_per_cluster * bytes_per_sector;
    values[1] = (long long)total.QuadPart;
    values[2] = (long long)free.QuadPart;
    values[3] = (long long)available.QuadPart;
    return 0;
}
#else
#include <sys/statvfs.h>

int quick_path_statvfs(const char *path, long long *values) {
    struct statvfs stats;
    int result = statvfs(path, &stats);
    if (result == 0) {
        values[0] = (long long)stats.f_frsize;
        values[1] = (long long)stats.f_blocks * values[0];
        values[2] = (long long)stats.f_bfree * values[0];
        values[3] = (long long)stats.f_bavail * values[0];
    }
    return result;
}
#endif
