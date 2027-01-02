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

/** Opens a logo once, when it is uploaded, and stores only the small picture that is drawn from it. */
@Service
class LogoUploadService {

    private final FileStorage files;
    private final LogoOpener opener;
    private final ShopService shops;
    private final LogoProperties settings;

    LogoUploadService(FileStorage files, LogoOpener opener, ShopService shops, LogoProperties settings) {
        this.files = files;
        this.opener = opener;
        this.shops = shops;
        this.settings = settings;
    }

    ShopResponse upload(SignedInUser me, SentFile file) {
        files.requireOpen();
        if (file.size() > settings.maxSize().toBytes()) {
            throw new ApiException(ErrorCode.PAYLOAD_TOO_LARGE);
        }
        FileType type = FileType.of(file);
        PictureSize size = PictureSize.of(file, type)
                .filter(this::fits)
                .orElseThrow(() -> new ApiException(ErrorCode.FILE_NOT_ACCEPTED));
        files.requireAcceptable(me.shopId(), file);
        byte[] logo = opener.open(me.shopId(), file, type, size);
        StoredFile stored = files.storeOwn(me.shopId(), logo, FileType.PNG);
        return shops.changeLogo(me, stored);
    }

    private boolean fits(PictureSize picture) {
        return picture.width() <= settings.maxPixels() && picture.height() <= settings.maxPixels();
    }
}
