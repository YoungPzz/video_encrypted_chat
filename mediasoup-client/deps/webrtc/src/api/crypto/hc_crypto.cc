#include "api/crypto/hc_crypto.h"
#include <cstring>

// 定义静态常量：预定义的固定 SM4 密钥和 CTR
namespace webrtc {
    const uint8_t HCCrypto::DEFAULT_SM4_KEY[16] = {
        0x01, 0x23, 0x45, 0x67, 0x89, 0xAB, 0xCD, 0xEF,
        0xFE, 0xDC, 0xBA, 0x98, 0x76, 0x54, 0x32, 0x10
    };
    
    const uint8_t HCCrypto::DEFAULT_SM4_CTR[16] = {
        0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x01
    };

    HCCrypto::HCCrypto(uint8_t fake_key, uint8_t postfix_byte)
            : fake_key_(fake_key), 
              postfix_byte_(postfix_byte),
              use_sm4_encryption_(true) {
        
        // 初始化 SM4 密钥上下文（使用预定义的固定密钥）
        memcpy(sm4_key_bytes_, DEFAULT_SM4_KEY, 16);
        sm4_set_encrypt_key(&sm4_key_, sm4_key_bytes_);
        
        // 初始化 CTR（使用预定义的固定 CTR）
        memcpy(sm4_ctr_, DEFAULT_SM4_CTR, 16);
    }
// 实现 GetMaxCiphertextByteSize 方法
    size_t HCCrypto::GetMaxCiphertextByteSize(
            cricket::MediaType media_type,
            size_t frame_size) {
        return frame_size + 1;
    }

    int HCCrypto::Encrypt(cricket::MediaType media_type,
                          uint32_t ssrc,
                          rtc::ArrayView<const uint8_t> additional_data,
                          rtc::ArrayView<const uint8_t> frame,
                          rtc::ArrayView<uint8_t> encrypted_frame,
                          size_t* bytes_written) {
        if (fail_encryption_) return static_cast<int>(FakeEncryptionStatus::FORCED_FAILURE);

        int64_t start_time = rtc::TimeMicros();

        // 1. 识别 VP8 关键帧
        bool is_key_frame = false;
        if (media_type == cricket::MEDIA_TYPE_VIDEO && frame.size() > 0) {
            is_key_frame = ((frame[0] & 0x01) == 0);
        }

        // 2. 根据 use_sm4_encryption_ 定义判定逻辑total_avg
        // true -> 全量加密; false -> 仅关键帧加密
        bool perform_crypto = use_sm4_encryption_ ? true : is_key_frame;

        RTC_CHECK_EQ(frame.size() + 1, encrypted_frame.size());

        if (perform_crypto) {
            // 原子读取 key_version_（无锁，高性能）
            int32_t local_key_version = key_version_.load(std::memory_order_relaxed);

            // 执行 SM4 加密运算
            uint8_t local_ctr[16];
            memcpy(local_ctr, sm4_ctr_, 16);
            sm4_ctr_encrypt(&sm4_key_, local_ctr, frame.data(), frame.size(), encrypted_frame.data());
            // 后缀字节编码: 高位(0x80)表示加密, 低7位存储版本号(0-127)
            uint8_t postfix_byte = 0x80 | (local_key_version & 0x7F);
            encrypted_frame[frame.size()] = postfix_byte;

            // 打印加密信息 (如果不需要每帧都打印，建议注释掉这行以提升性能)
            // RTC_LOG(LS_WARNING) << "[HCCrypto] Encrypt - key_version: " << local_key_version
            //                    << ", frame size: " << frame.size();
        } else {
            // 不满足加密条件（即：Mode为关键帧模式且当前是P帧），执行透传
            memcpy(encrypted_frame.data(), frame.data(), frame.size());
            encrypted_frame[frame.size()] = 0x00; // 未加密帧，版本号为0
        }

        *bytes_written = frame.size() + 1;
        int64_t elapsed_us = rtc::TimeMicros() - start_time;

        // 3. 数据统计与对比处理
        if (media_type == cricket::MEDIA_TYPE_VIDEO) {
            v_total_us_ += elapsed_us;
            v_frame_count_++;
            v_total_bytes_ += frame.size(); // <--- 新增：累加当前帧的字节数

            if (is_key_frame) {
                v_key_frame_count_++;
                v_key_frame_total_us_ += elapsed_us;
                if (elapsed_us > v_max_us_) v_max_us_ = elapsed_us;
            }

            // 每凑齐 300 帧输出一次报告
            if (v_frame_count_ >= 300) {
                double total_avg = static_cast<double>(v_total_us_) / v_frame_count_;
                double key_avg = (v_key_frame_count_ > 0) ? (double)v_key_frame_total_us_ / v_key_frame_count_ : 0;
                double avg_frame_size = static_cast<double>(v_total_bytes_) / v_frame_count_; // <--- 新增：计算平均帧大小

                RTC_LOG(LS_WARNING) << ">>> [Encrypt Contrast Report] <<<"
                                    << "\n| Current Mode: " << (use_sm4_encryption_ ? "FULL-ENCRYPT" : "KEY-FRAME-ONLY")
                                    << "\n| Total System Avg: " << total_avg << " us"
                                    << "\n| I-Frame Crypto Avg: " << key_avg << " us"
                                    << "\n| Max Jitter (I-Frame): " << v_max_us_ << " us"
                                    << "\n| Avg Frame Size: " << avg_frame_size << " bytes"  // <--- 新增：输出到日志
                                    << "\n| Sample Frames: " << v_frame_count_ << " (Keys: " << v_key_frame_count_ << ")";

                // 重置统计量，准备下一个 300 帧周期的统计
                v_total_us_ = 0;
                v_frame_count_ = 0;
                v_key_frame_count_ = 0;
                v_key_frame_total_us_ = 0;
                v_max_us_ = 0;
                v_total_bytes_ = 0; // <--- 新增：重置字节计数器
            }
        }
        return static_cast<int>(FakeEncryptionStatus::OK);
    }

    void HCCrypto::SetFakeKey(uint8_t fake_key) {
        fake_key_ = fake_key;
        // 同时更新 SM4 密钥（使用 fake_key 填充 16 字节）
        memset(sm4_key_bytes_, fake_key, 16);
        sm4_set_encrypt_key(&sm4_key_, sm4_key_bytes_);
    }

    uint8_t HCCrypto::GetFakeKey() const {
        return fake_key_;
    }

    void HCCrypto::SetPostfixByte(uint8_t postfix_byte) {
        postfix_byte_ = postfix_byte;
    }

    uint8_t HCCrypto::GetPostfixByte() const {
        return postfix_byte_;
    }

    void HCCrypto::SetFailEncryption(bool fail_encryption) {
        fail_encryption_ = fail_encryption;
    }

    // SM4 相关方法实现
    void HCCrypto::SetSM4Key(const uint8_t key[16]) {
        memcpy(sm4_key_bytes_, key, 16);
        sm4_set_encrypt_key(&sm4_key_, sm4_key_bytes_);
        RTC_LOG(LS_INFO) << "[HCCrypto] SM4 key updated, encryption enabled";
    }

    void HCCrypto::SetSM4CTR(const uint8_t ctr[16]) {
        memcpy(sm4_ctr_, ctr, 16);
        RTC_LOG(LS_INFO) << "[HCCrypto] SM4 CTR updated";
    }

    void HCCrypto::EnableSM4Encryption(bool enable) {
        use_sm4_encryption_ = enable;
        RTC_LOG(LS_INFO) << "[HCCrypto] SM4 encryption " << (enable ? "enabled" : "disabled");
    }

    void HCCrypto::SetSM4KeyWithVersion(const uint8_t key[16], int32_t version) {
        memcpy(sm4_key_bytes_, key, 16);
        sm4_set_encrypt_key(&sm4_key_, sm4_key_bytes_);
        key_version_.store(version, std::memory_order_relaxed);
        RTC_LOG(LS_INFO) << "[HCCrypto] SM4 key updated with version: " << version;
    }

    int32_t HCCrypto::GetKeyVersion() const {
        return key_version_;
    }
}  // namespace webrtc