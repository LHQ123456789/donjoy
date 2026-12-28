package dev.donjoy.dto;

import lombok.Getter;
import lombok.Setter;

/** 仅支持手机验证码登录，验证码保留前导零。 */
@Getter
@Setter
public class LoginFormDTO {
    private String phone;
    private String code;
}
