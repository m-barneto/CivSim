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

struct GroundBounds {
    int32_t west_x;
    int32_t east_x;
    int32_t north_z;
    int32_t south_z;

    GroundBounds shifted_by(int32_t x, int32_t z) const;
};

struct PlotKind {
    int32_t id;
    std::string name;
    GroundBounds footprint;
    int32_t clearing_labour;
    int32_t build_labour;
    std::vector<int32_t> goods_needed_by_goods_id;
    int32_t stock_capacity;

    bool holds_stock() const;
};

struct PlotKindCatalogue {
    std::filesystem::path file_path;
    std::vector<PlotKind> plot_kinds;

    bool contains(int32_t plot_kind_id) const;
    const PlotKind& named(const std::string& plot_kind_name) const;
    std::vector<std::string> names() const;
};

struct Caravan {
    int32_t settler_count;
    std::vector<int32_t> goods_amounts_by_goods_id;
};

GoodsCatalogue read_goods_catalogue(const std::filesystem::path& file_path);
PlotKindCatalogue read_plot_kind_catalogue(const std::filesystem::path& file_path, const GoodsCatalogue& goods);
Caravan read_caravan(const std::filesystem::path& file_path, const GoodsCatalogue& catalogue);

#endif
