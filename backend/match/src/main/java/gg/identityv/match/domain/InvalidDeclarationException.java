package gg.identityv.match.domain;

import gg.identityv.common.exception.BusinessException;
import org.springframework.http.HttpStatus;

public class InvalidDeclarationException extends BusinessException {

    public InvalidDeclarationException(String message) {
        super(HttpStatus.BAD_REQUEST, message);
    }
}
