#include "data_files.h"

#include <algorithm>
#include <charconv>
#include <fstream>
#include <numeric>
#include <sstream>
#include <stdexcept>

namespace {

struct DataLine {
    int32_t line_number;
    std::vector<std::string> words;
};

std::vector<DataLine> read_data_lines(const std::filesystem::path& file_path) {
    std::ifstream file(file_path);
    if (!file) {
        throw std::runtime_error("cannot open data file " + file_path.string());
    }
    std::vector<DataLine> data_lines;
    std::string line;
    for (int32_t line_number = 1; std::getline(file, line); ++line_number) {
        std::istringstream line_words(line);
        DataLine data_line{line_number, {}};
        for (std::string word; line_words >> word;) {
            data_line.words.push_back(word);
        }
        if (!data_line.words.empty()) {
            data_lines.push_back(data_line);
        }
    }
    return data_lines;
}

[[noreturn]] void fail_at(const std::filesystem::path& file_path, const DataLine& data_line,
        const std::string& reason) {
    throw std::runtime_error(file_path.string() + ":" + std::to_string(data_line.line_number) + ": " + reason);
}

int32_t parse_amount(const std::filesystem::path& file_path, const DataLine& data_line, const std::string& word) {
    int32_t amount = 0;
    auto [parsed_end, error] = std::from_chars(word.data(), word.data() + word.size(), amount);
    if (error != std::errc() || parsed_end != word.data() + word.size() || amount < 0) {
        fail_at(file_path, data_line, "expected a whole number that is not negative, got '" + word + "'");
    }
    return amount;
}

int32_t parse_offset(const std::filesystem::path& file_path, const DataLine& data_line, const std::string& word) {
    int32_t offset = 0;
    auto [parsed_end, error] = std::from_chars(word.data(), word.data() + word.size(), offset);
    if (error != std::errc() || parsed_end != word.data() + word.size()) {
        fail_at(file_path, data_line, "expected a whole number, got '" + word + "'");
    }
    return offset;
}

PlotKind read_plot_kind(const std::filesystem::path& file_path, const DataLine& data_line,
        const GoodsCatalogue& goods, int32_t plot_kind_id) {
    const std::vector<std::string>& words = data_line.words;
    PlotKind plot_kind{plot_kind_id, words[0], {}, 0, 0, std::vector<int32_t>(goods.goods_names.size(), 0), 0};
    bool has_footprint = false;
    auto word_after = [&](size_t& index) -> const std::string& {
        if (++index >= words.size()) {
            fail_at(file_path, data_line, "'" + words[index - 1] + "' is missing its value");
        }
        return words[index];
    };
    for (size_t index = 1; index < words.size(); ++index) {
        const std::string& keyword = words[index];
        if (keyword == "footprint") {
            plot_kind.footprint.west_x = parse_offset(file_path, data_line, word_after(index));
            plot_kind.footprint.east_x = parse_offset(file_path, data_line, word_after(index));
            plot_kind.footprint.north_z = parse_offset(file_path, data_line, word_after(index));
            plot_kind.footprint.south_z = parse_offset(file_path, data_line, word_after(index));
            has_footprint = true;
        } else if (keyword == "clearing") {
            plot_kind.clearing_labour = parse_amount(file_path, data_line, word_after(index));
        } else if (keyword == "labour") {
            plot_kind.build_labour = parse_amount(file_path, data_line, word_after(index));
        } else if (keyword == "capacity") {
            plot_kind.stock_capacity = parse_amount(file_path, data_line, word_after(index));
        } else if (keyword == "needs") {
            const std::string& goods_name = word_after(index);
            if (!goods.contains(goods_name)) {
                fail_at(file_path, data_line, "Goods '" + goods_name + "' is not in the Goods catalogue "
                    + goods.file_path.string());
            }
            plot_kind.goods_needed_by_goods_id[goods.id_of(goods_name)] =
                parse_amount(file_path, data_line, word_after(index));
        } else {
            fail_at(file_path, data_line, "expected 'footprint <west> <east> <north> <south>', 'clearing <labour>', "
                "'labour <labour>', 'capacity <amount>' or 'needs <goods> <amount>', got '" + keyword + "'");
        }
    }
    if (!has_footprint || plot_kind.footprint.west_x > plot_kind.footprint.east_x
            || plot_kind.footprint.north_z > plot_kind.footprint.south_z) {
        fail_at(file_path, data_line, "Plot kind '" + plot_kind.name
            + "' needs a 'footprint <west> <east> <north> <south>' with west <= east and north <= south");
    }
    if (plot_kind.clearing_labour == 0) {
        fail_at(file_path, data_line, "Plot kind '" + plot_kind.name + "' needs 'clearing <labour>' above 0");
    }
    const std::vector<int32_t>& goods_needed = plot_kind.goods_needed_by_goods_id;
    if (std::accumulate(goods_needed.begin(), goods_needed.end(), 0) > 0 && plot_kind.build_labour == 0) {
        fail_at(file_path, data_line, "Plot kind '" + plot_kind.name + "' needs Goods but no 'labour <labour>'");
    }
    return plot_kind;
}

}

GroundBounds GroundBounds::shifted_by(int32_t x, int32_t z) const {
    return GroundBounds{west_x + x, east_x + x, north_z + z, south_z + z};
}

bool PlotKind::holds_stock() const {
    return stock_capacity > 0;
}

bool PlotKindCatalogue::contains(int32_t plot_kind_id) const {
    return plot_kind_id >= 0 && plot_kind_id < static_cast<int32_t>(plot_kinds.size());
}

const PlotKind& PlotKindCatalogue::named(const std::string& plot_kind_name) const {
    for (const PlotKind& plot_kind : plot_kinds) {
        if (plot_kind.name == plot_kind_name) {
            return plot_kind;
        }
    }
    throw std::runtime_error("Plot kind catalogue " + file_path.string() + " does not contain '" + plot_kind_name + "'");
}

std::vector<std::string> PlotKindCatalogue::names() const {
    std::vector<std::string> plot_kind_names;
    for (const PlotKind& plot_kind : plot_kinds) {
        plot_kind_names.push_back(plot_kind.name);
    }
    return plot_kind_names;
}

bool GoodsCatalogue::contains(const std::string& goods_name) const {
    return std::find(goods_names.begin(), goods_names.end(), goods_name) != goods_names.end();
}

int32_t GoodsCatalogue::id_of(const std::string& goods_name) const {
    auto found = std::find(goods_names.begin(), goods_names.end(), goods_name);
    if (found == goods_names.end()) {
        throw std::runtime_error("Goods catalogue " + file_path.string() + " does not contain '" + goods_name + "'");
    }
    return static_cast<int32_t>(found - goods_names.begin());
}

GoodsCatalogue read_goods_catalogue(const std::filesystem::path& file_path) {
    GoodsCatalogue catalogue{file_path, {}};
    for (const DataLine& data_line : read_data_lines(file_path)) {
        if (data_line.words.size() != 1) {
            fail_at(file_path, data_line, "expected one Goods name on the line");
        }
        if (catalogue.contains(data_line.words[0])) {
            fail_at(file_path, data_line, "Goods '" + data_line.words[0] + "' is listed twice");
        }
        catalogue.goods_names.push_back(data_line.words[0]);
    }
    return catalogue;
}

PlotKindCatalogue read_plot_kind_catalogue(const std::filesystem::path& file_path, const GoodsCatalogue& goods) {
    PlotKindCatalogue catalogue{file_path, {}};
    for (const DataLine& data_line : read_data_lines(file_path)) {
        std::vector<std::string> names = catalogue.names();
        if (std::find(names.begin(), names.end(), data_line.words[0]) != names.end()) {
            fail_at(file_path, data_line, "Plot kind '" + data_line.words[0] + "' is listed twice");
        }
        catalogue.plot_kinds.push_back(read_plot_kind(file_path, data_line, goods,
            static_cast<int32_t>(catalogue.plot_kinds.size())));
    }
    return catalogue;
}

Caravan read_caravan(const std::filesystem::path& file_path, const GoodsCatalogue& catalogue) {
    Caravan caravan{0, std::vector<int32_t>(catalogue.goods_names.size(), 0)};
    for (const DataLine& data_line : read_data_lines(file_path)) {
        const std::vector<std::string>& words = data_line.words;
        if (words.size() == 2 && words[0] == "settlers") {
            caravan.settler_count = parse_amount(file_path, data_line, words[1]);
        } else if (words.size() == 3 && words[0] == "goods") {
            if (!catalogue.contains(words[1])) {
                fail_at(file_path, data_line, "Goods '" + words[1] + "' is not in the Goods catalogue "
                    + catalogue.file_path.string());
            }
            caravan.goods_amounts_by_goods_id[catalogue.id_of(words[1])] = parse_amount(file_path, data_line, words[2]);
        } else {
            fail_at(file_path, data_line, "expected 'settlers <count>' or 'goods <name> <amount>'");
        }
    }
    if (caravan.settler_count == 0) {
        throw std::runtime_error(file_path.string()
            + ": the Caravan needs a 'settlers <count>' line with at least one Settler");
    }
    return caravan;
}
