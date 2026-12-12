#include "data_files.h"

#include <algorithm>
#include <charconv>
#include <fstream>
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
