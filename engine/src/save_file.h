#ifndef CIVSIM_SAVE_FILE_H
#define CIVSIM_SAVE_FILE_H

#include <cstdint>
#include <filesystem>
#include <fstream>
#include <string>

class SaveFileWriter {
public:
    explicit SaveFileWriter(const std::filesystem::path& save_file);

    void write_integer(const char* field_name, int64_t value);
    void write_real(const char* field_name, double value);
    void write_word(const char* field_name, const std::string& value);
    void replace_save_file();

private:
    void write_field(const char* field_name, const std::string& value);

    const std::filesystem::path save_file;
    const std::filesystem::path unfinished_save_file;
    std::ofstream stream;
};

class SaveFileReader {
public:
    explicit SaveFileReader(const std::filesystem::path& save_file);

    int64_t read_int64(const char* field_name, int64_t minimum, int64_t maximum);
    int32_t read_int32(const char* field_name, int32_t minimum, int32_t maximum);
    double read_real(const char* field_name);
    std::string read_word(const char* field_name);
    void expect_end();
    [[noreturn]] void fail(const std::string& reason) const;

private:
    std::string read_field(const char* field_name);

    const std::filesystem::path save_file;
    std::ifstream stream;
    int32_t line_number = 0;
};

#endif
