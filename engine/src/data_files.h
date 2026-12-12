#ifndef CIVSIM_DATA_FILES_H
#define CIVSIM_DATA_FILES_H

#include <cstdint>
#include <filesystem>
#include <string>
#include <vector>

struct GoodsCatalogue {
    std::filesystem::path file_path;
    std::vector<std::string> goods_names;

    bool contains(const std::string& goods_name) const;
    int32_t id_of(const std::string& goods_name) const;
};

struct Caravan {
    int32_t settler_count;
    std::vector<int32_t> goods_amounts_by_goods_id;
};

GoodsCatalogue read_goods_catalogue(const std::filesystem::path& file_path);
Caravan read_caravan(const std::filesystem::path& file_path, const GoodsCatalogue& catalogue);

#endif
