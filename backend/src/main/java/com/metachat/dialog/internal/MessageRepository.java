package com.metachat.dialog.internal;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface MessageRepository extends JpaRepository<MessageEntity, Long> {

    List<MessageEntity> findByDialogIdOrderByIdAsc(String dialogId);

    // Bulk delete: derived deleteBy гидратировал бы все сообщения (TEXT content/meta) и делал N DELETE.
    // Вызывается внутри @Transactional DialogService.delete; каскадов/листенеров у MessageEntity нет.
    @Modifying
    @Query("delete from MessageEntity m where m.dialogId = :dialogId")
    void deleteByDialogId(@Param("dialogId") String dialogId);
}