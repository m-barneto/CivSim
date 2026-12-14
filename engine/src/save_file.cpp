#include "save_file.h"

#include <charconv>
#include <cmath>
#include <limits>
#include <stdexcept>
#include <system_error>

namespace {

constexpr int64_t SAVE_FORMAT_VERSION = 5;
constexpr const char* SAVE_FORMAT_VERSION_FIELD = "civsim_save_format_version";

std::filesystem::path unfinished_path_of(const std::filesystem::path& save_file) {
    std::filesystem::path unfinished_save_file = save_file;
    unfinished_save_file += ".unfinished";
    return unfinished_save_file;
}

}

SaveFileWriter::SaveFileWriter(const std::filesystem::path& save_file)
    : save_file(save_file),
      unfinished_save_file(unfinished_path_of(save_file)),
      stream(unfinished_save_file, std::ios::binary | std::ios::trunc) {
    if (!stream) {
        throw std::runtime_error("cannot open " + unfinished_save_file.string() + " to write the save file");
    }
    write_integer(SAVE_FORMAT_VERSION_FIELD, SAVE_FORMAT_VERSION);
}

void SaveFileWriter::write_integer(const char* field_name, int64_t value) {
    write_field(field_name, std::to_string(value));
}

void SaveFileWriter::write_real(const char* field_name, double value) {
    if (!std::isfinite(value)) {
        throw std::logic_error(std::string("field '") + field_name + "' cannot be saved because it is not finite");
    }
    char digits[64];
    auto [digits_end, error] = std::to_chars(digits, digits + sizeof(digits), value);
    if (error != std::errc()) {
        throw std::logic_error(std::string("field '") + field_name + "' could not be written as digits");
    }
    write_field(field_name, std::string(digits, digits_end));
}

void SaveFileWriter::write_word(const char* field_name, const std::string& value) {
    write_field(field_name, value);
}

void SaveFileWriter::write_field(const char* field_name, const std::string& value) {
    stream << field_name << ' ' << value << '\n';
}

void SaveFileWriter::replace_save_file() {
    stream.close();
    if (!stream) {
        throw std::runtime_error("writing " + unfinished_save_file.string() + " failed");
    }
    std::filesystem::rename(unfinished_save_file, save_file);
}

SaveFileReader::SaveFileReader(const std::filesystem::path& save_file)
    : save_file(save_file), stream(save_file, std::ios::binary) {
    if (!stream) {
        throw std::runtime_error("cannot open save file " + save_file.string());
    }
    int64_t format_version = read_int64(SAVE_FORMAT_VERSION_FIELD, 0, std::numeric_limits<int64_t>::max());
    if (format_version != SAVE_FORMAT_VERSION) {
        fail("the save file has format version " + std::to_string(format_version)
            + ", but this engine reads only format version " + std::to_string(SAVE_FORMAT_VERSION));
    }
}

int64_t SaveFileReader::read_int64(const char* field_name, int64_t minimum, int64_t maximum) {
    std::string value = read_field(field_name);
    int64_t number = 0;
    auto [parsed_end, error] = std::from_chars(value.data(), value.data() + value.size(), number);
    if (error != std::errc() || parsed_end != value.data() + value.size()) {
        fail(std::string("field '") + field_name + "' holds '" + value + "', which is not a whole number");
    }
    if (number < minimum || number > maximum) {
        fail(std::string("field '") + field_name + "' holds " + value + ", outside " + std::to_string(minimum)
            + " to " + std::to_string(maximum));
    }
    return number;
}

int32_t SaveFileReader::read_int32(const char* field_name, int32_t minimum, int32_t maximum) {
    return static_cast<int32_t>(read_int64(field_name, minimum, maximum));
}

double SaveFileReader::read_real(const char* field_name) {
    std::string value = read_field(field_name);
    double number = 0;
    auto [parsed_end, error] = std::from_chars(value.data(), value.data() + value.size(), number);
    if (error != std::errc() || parsed_end != value.data() + value.size() || !std::isfinite(number)) {
        fail(std::string("field '") + field_name + "' holds '" + value + "', which is not a finite number");
    }
    return number;
}

std::string SaveFileReader::read_word(const char* field_name) {
    return read_field(field_name);
}

void SaveFileReader::expect_end() {
    std::string line;
    ++line_number;
    if (std::getline(stream, line)) {
        fail("the save file goes on after its last field");
    }
}

void SaveFileReader::fail(const std::string& reason) const {
    throw std::runtime_error(save_file.string() + ":" + std::to_string(line_number) + ": " + reason);
}

std::string SaveFileReader::read_field(const char* field_name) {
    std::string line;
    ++line_number;
    if (!std::getline(stream, line)) {
        fail(std::string("the save file ends where field '") + field_name + "' was expected");
    }
    if (stream.eof()) {
        fail(std::string("the save file ends inside the line of field '") + field_name + "'");
    }
    size_t separator = line.find(' ');
    if (separator == std::string::npos || line.compare(0, separator, field_name) != 0
            || separator + 1 == line.size()) {
        fail(std::string("expected field '") + field_name + "' followed by its value, found '" + line + "'");
    }
    return line.substr(separator + 1);
}
