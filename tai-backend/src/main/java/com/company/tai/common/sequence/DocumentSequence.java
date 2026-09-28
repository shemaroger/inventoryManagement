package com.company.tai.common.sequence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "document_sequences")
@Getter @Setter @NoArgsConstructor
public class DocumentSequence {

    @Id
    private String name;

    @Column(name = "next_value", nullable = false)
    private Long nextValue;
}
