package org.example.infocenterai.constructors;

import org.example.infocenterai.drive.DriveController;
import org.example.infocenterai.request.RequestRepository;
import org.example.infocenterai.storage.StorageService;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class DriveControllerTest {

    @Test
    void testConstructor() {
        DriveController controller = new DriveController(
                Mockito.mock(StorageService.class),
                Mockito.mock(RequestRepository.class)
        );
        assertNotNull(controller);
    }
}
