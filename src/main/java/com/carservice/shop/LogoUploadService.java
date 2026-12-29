package com.carservice.shop;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.web.SentFile;
import com.carservice.storage.FileStorage;
import com.carservice.storage.FileType;
import com.carservice.storage.PictureSize;
import com.carservice.storage.StoredFile;
import com.carservice.tenancy.SignedInUser;
import org.springframework.stereotype.Service;

/** Checks a logo before it is stored. Unlike other pictures it is opened by the API itself, for reports. */
@Service
class LogoUploadService {

    private final FileStorage files;
    private final ShopService shops;
    private final LogoProperties settings;

    LogoUploadService(FileStorage files, ShopService shops, LogoProperties settings) {
        this.files = files;
        this.shops = shops;
        this.settings = settings;
    }

    ShopResponse upload(SignedInUser me, SentFile file) {
        files.requireOpen();
        if (file.size() > settings.maxSize().toBytes()) {
            throw new ApiException(ErrorCode.PAYLOAD_TOO_LARGE);
        }
        FileType type = FileType.of(file);
        PictureSize.of(file, type).filter(this::fits).orElseThrow(() -> new ApiException(ErrorCode.FILE_NOT_ACCEPTED));
        StoredFile logo = files.store(me.shopId(), file, type);
        return shops.changeLogo(me, logo);
    }

    private boolean fits(PictureSize picture) {
        return picture.width() <= settings.maxPixels() && picture.height() <= settings.maxPixels();
    }
}
